'use strict';
const fs = require('node:fs');
const path = require('node:path');
const read = p => fs.readFileSync(path.join(__dirname, p), 'utf8');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const bridge = read('app/src/main/java/com/codespace/android/NativePty.kt');
const native = read('app/src/main/cpp/native-pty.cpp');
const cmake = read('app/src/main/cpp/CMakeLists.txt');
const manifest = read('app/src/main/assets/codespace-web/js/app.js');
const gradle = read('app/build.gradle');
const ptyBinaryPath = path.join(__dirname, 'app/src/main/jniLibs/arm64-v8a/libcodespace_pty.so');
const ptyBinaryPresent = fs.existsSync(ptyBinaryPath);
const ptyBinaryImage = ptyBinaryPresent ? fs.readFileSync(ptyBinaryPath).toString('latin1') : '';
const ptyRequiredExports = ['startWithEnv', 'read', 'write', 'resize', 'waitForExit', 'stop', 'signal', 'closeFd', 'stopProcessGroup'].map(name => `Java_com_codespace_android_NativePty_${name}`);
const checks = [
  ['native PTY JNI library is part of the Android build', /add_library\(codespace_pty SHARED native-pty\.cpp\)/.test(cmake)],
  ['Gradle builds the PTY JNI library from the matching C++ source when NDK r27c is available', /tasks\.register\('buildNativePtyAndroid'\)/.test(gradle) && /aarch64-linux-android26-clang\+\+/.test(gradle) && /native-pty\.cpp/.test(gradle) && /buildNativePtyAndroid/.test(gradle)],
  ['Gradle stages JNI libraries under build/ without mutating checked-in binaries', /outputs\.dir\(ptyGeneratedJniRoot\)/.test(gradle) && /jniLibs\.srcDirs = \[ptyGeneratedJniRoot/.test(gradle) && /from ptySourceJniRoot/.test(gradle)],
  ['Gradle replaces the staged PTY binary only after dynamic JNI export verification', /ptyGeneratedLibrary/.test(gradle) && /ptyBinaryHasRequiredSymbols\(temporary\)/.test(gradle) && /temporary\.renameTo\(finalLibrary\)/.test(gradle)],
  ['legacy PTY binary retains the process-group cleanup JNI export when NDK is unavailable', ptyBinaryPresent && ptyBinaryImage.includes('Java_com_codespace_android_NativePty_stopProcessGroup')],
  ['a newly rebuilt PTY JNI library is checked with NDK llvm-nm dynamic symbols before replacement', /ptyJniRequiredSymbols\.every/.test(gradle) && /ptyNdkNm/.test(gradle) && /--dynamic/.test(gradle) && /--defined-only/.test(gradle) && /ptyBinaryHasRequiredSymbols\(temporary\)/.test(gradle) && /cmd', '\/c', ptyNdkCompiler/.test(gradle)],
  ['Android wrapper loads the compiled PTY library', /System\.loadLibrary\("codespace_pty"\)/.test(bridge)],
  ['runtime PTY health check probes all nine JNI entry points without spawning a shell', /NativePty\.startWithEnv\("", "", "", "", 0, 0, ""\)/.test(main) && /NativePty\.read\(-1, 1\)/.test(main) && /NativePty\.write\(-1, byteArrayOf\(\)\)/.test(main) && /NativePty\.resize\(-1, 80, 24\)/.test(main) && /NativePty\.waitForExit\(-1, 0\)/.test(main) && /NativePty\.stop\(-1, -1\)/.test(main) && /NativePty\.closeFd\(-1\)/.test(main) && /NativePty\.signal\(-1, -1, "SIGINT"\)/.test(main) && /NativePty\.stopProcessGroup\(-1\)/.test(main)],
  ['interactive terminal startup stops with a useful ABI diagnostic when PTY is incompatible', /val ptyStatus = nativePtyStatus\(\)[\s\S]{0,180}check\(ptyStatus\.first\)/.test(main) && /buildNativePtyAndroid/.test(main)],
  ['native PTY start calls bionic forkpty', /forkpty\(&master/.test(native)],
  ['selected shell receives a controlling PTY and starts interactively', /forkpty\(&master/.test(native) && /execve\(shell, shell_argv, envp\)/.test(native) && /execve\(linker_path, linker_argv, envp\)/.test(native) && /interactive_flag\[\] = "-i"/.test(native) && /NativePty\.startWithEnv\(cwd\.absolutePath, localRoot\.absolutePath, cacheDir\.absolutePath, shellExecutable\.absolutePath/.test(main)],
  ['child process is tied to the app lifecycle', /PR_SET_PDEATHSIG, SIGHUP/.test(native)],
  ['PTY read handles terminal close', /TIOCSWINSZ/.test(native) && /count <= 0\) return nullptr/.test(native)],
  ['PTY output uses a stateful UTF-8 decoder across read chunks', /newDecoder\(\)/.test(main) && /inputBuffer\.compact\(\)/.test(main) && /decoder\.decode\(inputBuffer, outputBuffer, endOfInput\)/.test(main)],
  ['terminal input writes through the PTY master', /NativePty\.write\(session\.ptyFd, bytes\)/.test(main) && /::write\(fd/.test(native)],
  ['terminal resize updates the kernel window size', /NativePty\.resize\(session\.ptyFd, cols, rows\)/.test(main) && /ioctl\(fd, TIOCSWINSZ/.test(native)],
  ['stop sends HUP, TERM and KILL to the terminal process group', /signal_group\(child, SIGHUP\)/.test(native) && /signal_group\(child, SIGTERM\)/.test(native) && /signal_group\(child, SIGKILL\)/.test(native)],
  ['terminal start route is wired', /"\/term\/start"\s*->\s*localTerminalStart\(body\)/.test(main)],
  ['terminal input route is wired', /"\/term\/write"\s*->\s*localTerminalWrite\(body\)/.test(main)],
  ['terminal resize route is wired', /"\/term\/resize"\s*->\s*localTerminalResize\(body\)/.test(main)],
  ['terminal stop/close and separately approved kill routes are wired', /"\/term\/stop", "\/term\/close"\s*->\s*localTerminalStop/.test(main) && /"\/term\/kill"\s*->\s*localTerminalSignal/.test(main)],
  ['PTY start requires explicit native approval', /localTerminalStart[\s\S]{0,2600}requestLocalApproval\("Start interactive Android terminal"/.test(main)],
  ['PTY imports SAF workspace into a private execution mirror', /localTerminalStart[\s\S]{0,300}prepareExecutionWorkspace\(\)/.test(main) && /finishExecutionWorkspace\(\)/.test(main)],
  ['PTY working directory is canonicalized inside Local workspace', /val cwd = safeFile\(body\.optString\("cwd", "\."\)[\s\S]{0,100}\.canonicalFile/.test(main)],
  ['shell selector accepts Android sh and verified bundled Bash', /androidShellExecutable\(shell\)/.test(main) && /androidBashExecutable\(\)/.test(main) && /AndroidBashRuntime\.ensureInstalled/.test(main)],
  ['terminal width and height are clamped', /optInt\("cols", 80\)\.coerceIn\(20, 300\)/.test(main) && /optInt\("rows", 24\)\.coerceIn\(5, 120\)/.test(main)],
  ['terminal input is bounded', /bytes\.size <= 16_384/.test(main)],
  ['terminal output remains bounded', /session\.output\.length > 200_000/.test(main)],
  ['local runtime reports measured PTY availability and terminal emulator support', /put\("ptyAvailable", nativePtyAvailable\(\)\)/.test(main) && /put\("terminalEmulator", true\)/.test(main)],
  ['PTY terminal list metadata survives refresh', /put\("pty", s\.ptyPid > 0\)/.test(main) && /put\("name", if \(s\.ptyPid > 0\)/.test(main)],
  ['one unified Activity destroy hook closes PTYs, runtimes and browser resources', (main.match(/override fun onDestroy\(\)/g) || []).length === 1 && /nativeTerminals\.values\.forEach/.test(main) && /pythonExecutor\.shutdownNow\(\)/.test(main) && /nativeHttpCancelled/.test(main)],
  ['xterm loads from local Android assets', /file:\/\/\/android_asset\/codespace-web/.test(manifest) && /codespace-native:\/\/local/.test(manifest)],
  ['Android Local uses polling instead of an unsupported EventSource', /connectTermStream\(id\)[\s\S]{0,150}codespace-native:\/\/local/.test(manifest)],
  ['xterm 6.0.0 and FitAddon 0.11.0 archives are hash pinned in Gradle', /xterm-6\.0\.0\.tgz/.test(gradle) && /addon-fit-0\.11\.0\.tgz/.test(gradle) && /TQwDdQGtwwDt\+2cgKDLn0IRaSxYu1tSUjgKarSDkUM0ZNiSRXFpjxEsvc\/Zgc5kq5omJ\+V0a8\/kIM2WD3sMOYg==/.test(gradle) && /jYcgT6xtVYhnhgxh3QgYDnnNMYTcf8ElbxxFzX0IZo\+vabQqSPAjC3c1wJrKB5E19VwQei89QCiZZP86DCPF7g==/.test(gradle) && /SHA-512 integrity verification failed/.test(gradle)],
  ['terminal UI assets are built into APK assets before merge', /prepareTerminalAssets/.test(gradle) && /endsWith\('Assets'\)[\s\S]{0,100}prepareTerminalAssets/.test(gradle)],
  ['xterm third-party licenses are copied into the build assets', /THIRD-PARTY-XTERM-LICENSES\.txt/.test(gradle)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android PTY source checks passed`);
process.exitCode = failed ? 1 : 0;
