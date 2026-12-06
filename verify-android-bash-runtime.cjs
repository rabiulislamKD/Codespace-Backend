'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const runtime = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidBashRuntime.kt'), 'utf8');
const native = fs.readFileSync(path.join(root, 'app/src/main/cpp/native-pty.cpp'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const builder = fs.readFileSync(path.join(root, 'scripts/build-bash-android.sh'), 'utf8');
const checks = [
  ['Bash runtime build is wired into APK preBuild', /dependsOn\(tasks\.named\('prepareBashRuntime'\)\)/.test(gradle)],
  ['both supported Android ABIs are built', /arm64-v8a x86_64/.test(builder)],
  ['GNU Bash source version is pinned', /VERSION=5\.2\.37/.test(builder)],
  ['GNU source archive checksum works with GNU and BSD host tools', /md5_file\s+"\$ARCHIVE"/.test(builder) && /md5sum/.test(builder) && /md5 -q/.test(builder) && /sha256_file/.test(builder)],
  ['Android NDK clang cross-compilers are selected', /aarch64-linux-android/.test(builder) && /x86_64-linux-android/.test(builder)],
  ['Bash runtime is bundled as APK assets', /generated\/bash-runtime\/assets/.test(gradle)],
  ['runtime chooses a supported device ABI', /Build\.SUPPORTED_ABIS/.test(runtime)],
  ['runtime validates SHA-256 before installation', /sha256\(temp\) != expected/.test(runtime)],
  ['runtime installs atomically and marks executable', /Os\.rename\(temp\.absolutePath, target\.absolutePath\)/.test(runtime) && /temp\.setExecutable\(true, true\)/.test(runtime) && !/target\.delete\(\)/.test(runtime)],
  ['Bash is exposed only after runtime installation', /AndroidBashRuntime\.ensureInstalled/.test(main)],
  ['non-interactive Bash starts through Android linker', /listOf\("\/system\/bin\/linker64", shellExecutable\.absolutePath, "-c", command\)/.test(main)],
  ['interactive PTY Bash starts through Android linker', /use_android_linker = strcmp\(shell_name, "bash"\) == 0/.test(native) && /if \(use_android_linker\) execve\(linker_path, linker_argv, envp\)/.test(native)],
  ['POSIX sh continues to execute directly', /else execve\(shell, shell_argv, envp\)/.test(native)],
  ['current Android release version, code and Node runtime are declared', /versionCode\s+\d+/.test(gradle) && /versionName\s+'3\.19\.1-android-v\d+\.\d+'/.test(gradle) && /buildConfigField\s+'String',\s+'NODE_RUNTIME_VERSION',\s+'\"24\.\d+\.\d+\"'/.test(gradle)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android Bash runtime checks passed`);
process.exitCode = failed ? 1 : 0;
