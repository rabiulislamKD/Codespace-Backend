'use strict';
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const vm = require('node:vm');
const { spawnSync } = require('node:child_process');
const root = __dirname;
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const cmake = fs.readFileSync(path.join(root, 'app/src/main/cpp/CMakeLists.txt'), 'utf8');
const cpp = fs.readFileSync(path.join(root, 'app/src/main/cpp/native-node.cpp'), 'utf8');
const runnerCpp = fs.readFileSync(path.join(root, 'app/src/main/cpp/native-node-runner.cpp'), 'utf8');
const service = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/NodeRuntimeService.kt'), 'utf8');
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const manifest = fs.readFileSync(path.join(root, 'app/src/main/AndroidManifest.xml'), 'utf8');
const ptyCpp = fs.readFileSync(path.join(root, 'app/src/main/cpp/native-pty.cpp'), 'utf8');
const checks = [
  ['Node Mobile 24.22.1 version is pinned', /nodeMobileVersion = '24\.22\.1-0'/.test(gradle) && /NODE_RUNTIME_VERSION', '"24\.22\.1"'/.test(gradle)],
  ['download points to pinned full-ICU Android asset', /nodejs-mobile-android-\$\{nodeMobileVersion\}\.zip/.test(gradle) && /fogtape\/nodejs-mobile/.test(gradle)],
  ['archive SHA-256 is pinned', /d6fd9f610fe5d81fede8f0d400c5a62723247725a19831835f15abf4f0604250/.test(gradle)],
  ['runtime download is performed before Android preBuild', /tasks\.named\('preBuild'\)\.configure \{ dependsOn\('prepareNodeMobileRuntime', 'prepareTerminalAssets', 'buildNativePtyAndroid'\) \}/.test(gradle)],
  ['download is checked before extraction', /sha256\(tmp\) != nodeMobileArchiveSha256/.test(gradle) && /sha256\(nodeMobileZip\) != nodeMobileArchiveSha256/.test(gradle)],
  ['archive traversal paths are rejected', /name\.startsWith\('\/'\)/.test(gradle) && /name\.split\('\/'\)\.any \{ it == '\.\.' \}/.test(gradle) && /target\.canonicalFile/.test(gradle)],
  ['extraction size is bounded', /350L \* 1024L \* 1024L/.test(gradle)],
  ['ARM64 and x86_64 runtime libraries are extracted', /bin\/arm64-v8a\/libnode\.so/.test(gradle) && /bin\/x86_64\/libnode\.so/.test(gradle)],
  ['Node headers are extracted and checked', /include\/node\/node\.h/.test(gradle) && /include\/node\/node_version\.h/.test(gradle)],
  ['APK jniLibs includes generated Node binaries', /generated\/node-mobile\/jni/.test(gradle)],
  ['only the release-tested ARM64 Android ABI is packaged', /abiFilters 'arm64-v8a'/.test(gradle) && !/abiFilters[^\n]*x86_64/.test(gradle)],
  ['Android NDK r27c is pinned at the android DSL level', /android \{[\s\S]{0,250}ndkVersion '27\.2\.12479018'/.test(gradle) && !/defaultConfig \{[\s\S]{0,300}ndkVersion/.test(gradle)],
  ['CMake imports libnode for the active Android ABI', /jni\/\$\{ANDROID_ABI\}\/libnode\.so/.test(cmake)],
  ['CMake links the JNI bridge to libnode', /target_link_libraries\(codespace_node PRIVATE node/.test(cmake)],
  ['standalone Node runner is built and packaged beside libnode', /add_executable\(codespace_node_runner native-node-runner\.cpp\)/.test(cmake) && /RUNTIME_OUTPUT_DIRECTORY \"\$\{CODESPACE_NODE_ROOT\}\/jni\/\$\{ANDROID_ABI\}\"/.test(cmake) && /OUTPUT_NAME \"codespace-node-runner\"/.test(cmake) && /node::Start\(argc, argv\)/.test(runnerCpp)],
  ['runner links against the pinned libnode for the active ABI', /target_link_libraries\(codespace_node_runner PRIVATE node/.test(cmake) && /target_include_directories\(codespace_node_runner PRIVATE/.test(cmake)],
  ['Android extracts native libraries so the Node runner is executable', /android:extractNativeLibs=\"true\"/.test(manifest) && /useLegacyPackaging = true/.test(gradle)],
  ['JNI bridge calls node::Start', /node::Start\(count, argv\.data\(\)\)/.test(cpp)],
  ['Node runtime isolates its own process group for child cleanup', /setpgid\(0, 0\)/.test(cpp) && /getpgrp\(\) != getpid\(\)/.test(cpp)],
  ['Node Stop kills the isolated process group and child descendants', /nativeStopNodeProcessGroup/.test(cpp) && /kill\(-group, SIGKILL\)/.test(cpp) && /nativeStopNodeProcessGroup\(\)/.test(service) && /stopProcessGroup/.test(ptyCpp) && /NativePty\.stopProcessGroup/.test(main)],
  ['JNI passes the executable path and Android shell path into the embedded runtime environment', /jnode_executable/.test(cpp) && /CODESPACE_NODE_EXECUTABLE/.test(cpp) && /CODESPACE_NODE_SHELL/.test(cpp) && /nodeExecutablePath/.test(service)],
  ['Node service only advertises child processes when packaged runner is executable', /libcodespace-node-runner\.so/.test(service) && /runner\.isFile && runner\.canExecute\(\)/.test(service) && /supportsChildProcesses/.test(main) && /supportsFork/.test(main) && /maxActiveChildProcessesPerNodeProcess/.test(main)],
  ['JNI bridge sets app-private HOME and TMPDIR before startup', /setenv\("HOME"/.test(cpp) && /setenv\("TMPDIR"/.test(cpp)],
  ['portable V8 compile cache is enabled', /NODE_COMPILE_CACHE_PORTABLE/.test(cpp) && /NODE_COMPILE_CACHE"/.test(cpp)],
  ['stdout and stderr are captured through a native pipe', /pipe\(output_pipe\)/.test(cpp) && /dup2\(output_pipe\[1\], STDOUT_FILENO\)/.test(cpp) && /dup2\(output_pipe\[1\], STDERR_FILENO\)/.test(cpp)],
  ['native pipe caps disk output at 1.5 MB even for direct fd writes', /kMaxCapturedOutput = 1500000/.test(cpp) && /keep = std::min/.test(cpp) && /keep < static_cast<size_t>\(n\)/.test(cpp)],
  ['native capture continues draining output after reaching its cap', /continue; \/\/ keep draining even when the on-disk limit is reached/.test(cpp) && /capture_thread\.join\(\)/.test(cpp)],
  ['Node service loads native libraries in its own process', /System\.loadLibrary\("node"\)/.test(service) && /System\.loadLibrary\("codespace_node"\)/.test(service)],
  ['Node service runs in a dedicated Android process', /android:process="\:node_runtime"/.test(manifest)],
  ['foreground-service permissions and declared type are present', /FOREGROUND_SERVICE_SPECIAL_USE/.test(manifest) && /foregroundServiceType="specialUse"/.test(manifest)],
  ['session IDs are validated before use', /andnode_\[a-f0-9\]\{16\}/.test(service)],
  ['service validates app-private workspace cwd', /Node working directory escapes the Local workspace/.test(service)],
  ['service permits only one active Node session per process', /running\.compareAndSet\(false, true\)/.test(service) && /nodeProcessAlive/.test(main) && /existingRun/.test(main) && /Another Node\.js session is still active/.test(main) && /Reconcile stale session flags/.test(main) && !/finally \{[\s\S]{0,80}running\.set\(false\)/.test(service)],
  ['service process is restarted after each Node invocation', /one-shot embedded runtime/.test(service) && /Process\.killProcess\(Process\.myPid\(\)\)/.test(service)],
  ['local Node execution requires explicit user approval', main.includes('requestLocalApproval(if (debug)') && main.includes('Run Node.js under debugger') && main.includes('Run Node.js code')],
  ['inline and script execution limits are enforced', /512 \* 1024/.test(main) && /8L \* 1024L \* 1024L/.test(main)],
  ['foreground Node timeout is capped at 600 seconds', /coerceIn\(1, 600\)/.test(main)],
  ['foreground timeout stops Node unless background was explicitly requested', /if \(background\) return/.test(main) && /Foreground timeout means stop the process/.test(main) && /localNodeTerminalStop\(id\)/.test(main)],
  ['output limit and truncation message are present', /limit = 1500000/.test(service) && /Node output truncated at 1\.5 MB/.test(service)],
  ['runtime reports npm CLI and PTY limitations without falsely disabling conditional child-process support', /supportsNpmInstall", false/.test(main) && /supportsChildProcesses", File\(applicationInfo\.nativeLibraryDir/.test(main) && /supportsPty", false/.test(main)],
  ['DAP adapter and editor integration are reported explicitly', /debuggerAdapterAvailable", true/.test(main) && /debuggerEditorIntegrated", true/.test(main)],
  ['Node run and status APIs are wired', /"\/runtime\/node\/run", "\/runtime\/node\/exec" -> localNodeRun/.test(main) && /"\/runtime\/node\/status"/.test(main)],
  ['terminal session read/stop/list includes Node sessions', /rawId\.startsWith\("andnode_"\)/.test(main) && /localNodeTerminalStop\(rawId\)/.test(main) && /localNodeTerminalList\(\)/.test(main)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }

// Extract the exact JS preloader generated by the Kotlin service, substitute
// its JSON-quoted path, then validate and exercise it with the host Node test.
const hookMatch = service.match(/return """([\s\S]*?)"""\.trimIndent\(\)/);
if (!hookMatch) {
  console.log('FAIL Node exit/output hook source can be extracted'); failed++;
} else {
  const hook = hookMatch[1].replace('$statusJson', JSON.stringify(path.join(os.tmpdir(), 'codespace-node-status.json'))).trim();
  try { new vm.Script(hook); console.log('PASS generated Node hook has valid JavaScript syntax'); }
  catch (e) { console.log(`FAIL generated Node hook JavaScript syntax: ${e.message}`); failed++; }
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'codespace-node-hook-'));
  try {
    const hookFile = path.join(tmp, 'hook.cjs');
    const statusFile = path.join(tmp, 'status.json');
    fs.writeFileSync(statusFile, JSON.stringify({ id: 'andnode_0123456789abcdef', command: 'node test.js', cwd: '/workspace' }));
    fs.writeFileSync(hookFile, hook.replace(JSON.stringify(path.join(os.tmpdir(), 'codespace-node-status.json')), JSON.stringify(statusFile)) + '\n');
    const exitProgram = `const fs=require('node:fs');const p=${JSON.stringify(statusFile)};const old=JSON.parse(fs.readFileSync(p,'utf8'));fs.writeFileSync(p,JSON.stringify({...old,pid:process.pid,status:'running'}));process.stdout.write('test-output\\n');process.exit(7);`;
    const child = spawnSync(process.execPath, ['--require', hookFile, '-e', exitProgram], { encoding: 'utf8', timeout: 10000 });
    const saved = JSON.parse(fs.readFileSync(statusFile, 'utf8'));
    const ok = child.status === 7 && child.stdout === 'test-output\n' && saved.id === 'andnode_0123456789abcdef' && saved.status === 'error' && saved.exitCode === 7;
    console.log(`${ok ? 'PASS' : 'FAIL'} Node exit hook preserves session metadata and records process.exit status`);
    if (!ok) failed++;
    const shellRun = spawnSync(process.execPath, ['-e', "require('node:child_process').exec('printf codespace-shell-ok', (e, out) => { if (e) { process.stderr.write(e.message); process.exit(1); } process.stdout.write(out); });"], { encoding: 'utf8', timeout: 10000, env: { ...process.env, NODE_OPTIONS: `--require=${hookFile}`, CODESPACE_NODE_SHELL: '/bin/sh' } });
    const shellOk = shellRun.status === 0 && shellRun.stdout === 'codespace-shell-ok';
    console.log(`${shellOk ? 'PASS' : 'FAIL'} exec defaults to the configured Android shell path`);
    if (!shellOk) failed++;
    const detachedRun = spawnSync(process.execPath, ['--require', hookFile, '-e', "try { require('node:child_process').spawn(process.execPath, [], { detached: true }); process.exit(1); } catch (e) { process.stdout.write(e.code || 'NO_CODE'); }"], { encoding: 'utf8', timeout: 10000 });
    const detachedOk = detachedRun.status === 0 && detachedRun.stdout === 'ERR_CODESPACE_DETACHED_CHILD_UNSUPPORTED';
    console.log(`${detachedOk ? 'PASS' : 'FAIL'} detached child processes are blocked so they cannot escape parent cleanup`);
    if (!detachedOk) failed++;
    const capProgram = `const cp=require('node:child_process');const children=[];let code='none';try{for(let i=0;i<8;i++)children.push(cp.spawn(process.execPath,['-e','setTimeout(()=>{},5000)'],{stdio:'ignore'}));try{cp.spawn(process.execPath,['-e','setTimeout(()=>{},5000)'],{stdio:'ignore'});}catch(e){code=e.code;}}finally{for(const c of children)c.kill('SIGKILL');}process.stdout.write(code);`;
    const capRun = spawnSync(process.execPath, ['-e', capProgram], { encoding: 'utf8', timeout: 15000, env: { ...process.env, NODE_OPTIONS: `--require=${hookFile}`, CODESPACE_NODE_EXECUTABLE: process.execPath } });
    const capOk = capRun.status === 0 && capRun.stdout === 'ERR_CODESPACE_CHILD_PROCESS_LIMIT';
    console.log(`${capOk ? 'PASS' : 'FAIL'} active child process count is capped at eight per Node process`);
    if (!capOk) failed++;
    const forkChild = path.join(tmp, 'fork-child.cjs');
    fs.writeFileSync(forkChild, "if (process.send) process.send({ pid: process.pid, execPath: process.execPath });\n");
    const forkProgram = `const fs=require('node:fs');const cp=require('node:child_process');const p=${JSON.stringify(statusFile)};fs.writeFileSync(p,JSON.stringify({id:'andnode_0123456789abcdef',pid:process.pid,status:'running'}));const c=cp.fork(${JSON.stringify(forkChild)},[],{silent:true});let message=null;c.on('message',m=>message=m);c.on('close',code=>{const saved=JSON.parse(fs.readFileSync(p,'utf8'));process.stdout.write(JSON.stringify({code,message,savedStatus:saved.status,savedPid:saved.pid}));});`;
    const forkRun = spawnSync(process.execPath, ['-e', forkProgram], { encoding: 'utf8', timeout: 15000, env: { ...process.env, NODE_OPTIONS: `--require=${hookFile}`, CODESPACE_NODE_EXECUTABLE: process.execPath } });
    const forkResult = (() => { try { return JSON.parse(forkRun.stdout); } catch (_) { return null; } })();
    const forkOk = forkRun.status === 0 && forkResult?.code === 0 && forkResult?.message?.execPath === process.execPath && forkResult?.savedStatus === 'running' && forkResult?.savedPid !== forkResult?.message?.pid;
    console.log(`${forkOk ? 'PASS' : 'FAIL'} child_process.fork uses the configured Node executable and child exit cannot finalize the parent session`);
    if (!forkOk) failed++;
    const large = spawnSync(process.execPath, ['--require', hookFile, '-e', "process.stdout.write('x'.repeat(1600000))"], { encoding: 'utf8', maxBuffer: 3 * 1024 * 1024, timeout: 10000 });
    const capped = large.status === 0 && large.stdout.length < 1600000 && large.stdout.includes('Node output truncated at 1.5 MB');
    console.log(`${capped ? 'PASS' : 'FAIL'} Node exit hook truncates oversized stdout`);
    if (!capped) failed++;
  } catch (e) { console.log(`FAIL Node hook execution: ${e.message}`); failed++; }
  finally { fs.rmSync(tmp, { recursive: true, force: true }); }
}
console.log(`\n${checks.length + (hookMatch ? 7 : 1) - failed}/${checks.length + (hookMatch ? 7 : 1)} Android Node runtime checks passed`);
process.exitCode = failed ? 1 : 0;
