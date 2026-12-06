'use strict';
const fs = require('node:fs');
const path = require('node:path');
const read = p => fs.readFileSync(path.join(__dirname, p), 'utf8');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const builder = read('app/src/main/java/com/codespace/android/AndroidTermuxNativePtyBuilder.kt');
const runtime = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const manifest = read('app/src/main/AndroidManifest.xml');
const gradle = read('app/build.gradle');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const route = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');
const symbols = [
  'startWithEnv', 'read', 'write', 'resize', 'waitForExit', 'stop', 'signal', 'closeFd', 'stopProcessGroup'
].map(s => `Java_com_codespace_android_NativePty_${s}`);
const legacyPty = fs.readFileSync(path.join(__dirname, 'app/src/main/jniLibs/arm64-v8a/libcodespace_pty.so'));
function readDynamicFunctions(bytes) {
  if (bytes.length < 64 || bytes[0] !== 0x7f || bytes.toString('ascii', 1, 4) !== 'ELF' || bytes[4] !== 2 || bytes[5] !== 1) return null;
  const type = bytes.readUInt16LE(16), machine = bytes.readUInt16LE(18);
  const sectionOffset = Number(bytes.readBigUInt64LE(40));
  const entrySize = bytes.readUInt16LE(58), count = bytes.readUInt16LE(60);
  if (sectionOffset < 64 || entrySize < 64 || !count || sectionOffset + entrySize * count > bytes.length) return null;
  const sections = [];
  for (let i = 0; i < count; i++) {
    const off = sectionOffset + i * entrySize;
    sections.push({ type: bytes.readUInt32LE(off + 4), offset: Number(bytes.readBigUInt64LE(off + 24)),
      size: Number(bytes.readBigUInt64LE(off + 32)), link: bytes.readUInt32LE(off + 40),
      entsize: Number(bytes.readBigUInt64LE(off + 56)) });
  }
  const names = new Set();
  for (const section of sections) {
    if (section.type !== 11 || section.link >= sections.length || section.entsize < 24 ||
        section.offset + section.size > bytes.length) continue;
    const strings = sections[section.link];
    if (strings.offset + strings.size > bytes.length) continue;
    for (let i = 0; i < section.size / section.entsize; i++) {
      const off = section.offset + i * section.entsize;
      const nameOffset = bytes.readUInt32LE(off), info = bytes[off + 4];
      const binding = info >>> 4, symbolType = info & 15, sectionIndex = bytes.readUInt16LE(off + 6);
      if (!nameOffset || sectionIndex === 0 || ![1, 2].includes(binding) || symbolType !== 2 || nameOffset >= strings.size) continue;
      const start = strings.offset + nameOffset, end = bytes.indexOf(0, start);
      if (end > start) names.add(bytes.toString('utf8', start, end));
    }
  }
  return { type, machine, names };
}
const legacyElf = readDynamicFunctions(legacyPty);
const checks = [
  ['Termux PTY build is an explicit, dedicated CodeSpace tool', /name: 'android_native_pty_build'/.test(tools) && /only when the runtime PTY JNI ABI probe fails/.test(tools)],
  ['tool bridge is limited to Android Local and validates a relative project folder', /case 'android_native_pty_build'/.test(bridge) && /androidLspLocal\(\)/.test(bridge) && /part === '\.\.'/.test(bridge)],
  ['native route is registered and reached through the device workspace endpoint', /"\/runtime\/native-pty\/build"\s*->\s*localNativePtyBuild\(body\)/.test(main) && /native-pty\\\/build/.test(route)],
  ['native route refuses SAF mirrors and projects outside the open workspace', /!state\.optBoolean\("mirrored", false\)/.test(main) && /Project folder resolves outside the opened workspace/.test(main)],
  ['ARM64, Termux installation and RUN_COMMAND permission are checked before user approval', /isArm64\(\)/.test(main) && /termuxInstalled\(this\)/.test(main) && /termuxPermissionGranted\(this\)/.test(main) && main.indexOf('termuxPermissionGranted(this)') < main.indexOf('requestLocalApproval(\n                \"Build CodeSpace ARM64 terminal PTY with Termux\"')],
  ['build requires the existing RUN_COMMAND permission and direct shared-storage access', /termuxPermissionGranted\(context\)/.test(builder) && /workspaceAccessible\(context, root\.path\)/.test(builder) && /outputDir\.path\.startsWith\(root\.path/.test(builder) && manifest.includes('com.termux.permission.RUN_COMMAND')],
  ['native build requires app-level approval before Termux is invoked', /requestLocalApproval\(\s*"Build CodeSpace ARM64 terminal PTY with Termux"/.test(main)],
  ['only fixed Termux bash path and fixed compiler script are invoked', /TERMUX_BASH_PATH/.test(builder) && /arrayOf\("-lc", script\)/.test(builder) && !/body\.optString\("command"/.test(builder)],
  ['builder does not install packages or run user-supplied build scripts', !/pkg\s+install|apt\s+install/.test(builder) && !/gradlew|build\.gradle.*exec/.test(builder)],
  ['on-device compiler targets ARM64 Android API 26', /--target=aarch64-linux-android26/.test(builder) && /SUPPORTED_ABIS\.any \{ it == "arm64-v8a" \}/.test(builder)],
  ['Termux NDK sysroot JNI and PTY headers are checked before compilation', /PREFIX\/include\/jni\.h/.test(builder) && /PREFIX\/include\/pty\.h/.test(builder) && !/PREFIX\/lib\/libc\+\+_shared\.so/.test(builder)],
  ['build dynamically checks all nine JNI exports', symbols.every(s => builder.includes(s)) && /llvm-nm/.test(builder) && /--dynamic --defined-only/.test(builder)],
  ['native PTY source uses no STL types or standard-library headers', !/std::|#include <(algorithm|chrono|thread|string|vector|cstdlib)>/.test(fs.readFileSync(path.join(__dirname, 'app/src/main/cpp/native-pty.cpp'), 'utf8'))],
  ['Termux linker search explicitly includes the NDK sysroot package libraries', /--target=aarch64-linux-android26/.test(builder) && /-isystem \"\$\{d\}PREFIX\/include\"/.test(builder) && /-L\\?\"\$\{d\}PREFIX\/lib\"/.test(builder)],
  ['desktop NDK build compiles the same source without linking a second C++ runtime', /-nostdlib\+\+/.test(gradle) && /-fno-exceptions/.test(gradle) && /-fno-rtti/.test(gradle)],
  ['Termux and desktop NDK compilers disable libc++ linkage and reject libc++_shared.so', /-nostdlib\+\+/.test(builder) && /libc\+\+_shared\.so/.test(builder) && /app runtime must remain untouched/.test(builder) && /'-nostdlib\+\+'/.test(gradle) && /temporaryInfo\.neededLibraries\.contains\('libc\+\+_shared\.so'\)/.test(gradle)],
  ['build checks AArch64 and rejects dependencies outside Android system libraries', /Type:\.\*DYN/.test(builder) && /Machine:\.\*AArch64/.test(builder) && /NEEDED/.test(builder) && /libc\.so\|libm\.so\|libdl\.so\|liblog\.so\|libandroid\.so/.test(builder) && /unsupported native dependency/.test(builder)],
  ['Termux output directory resolves to app/src/main/termuxJniLibs, beside cpp rather than inside cpp', builder.includes('MAIN_DIR=$(CDPATH= cd -- "${d}SRC_PARENT/.." && pwd -P)') && builder.includes('EXPECTED_DEST="${d}MAIN_DIR/termuxJniLibs"') && builder.includes('OUTPUT_REL = "app/src/main/termuxJniLibs/arm64-v8a"')],
  ['Kotlin accepts exactly the success marker emitted by the Termux script', builder.includes('SUCCESS_MARKER = "CODESPACE_PTY_BUILD_OK"') && builder.includes('lineSequence().any { it.trim() == SUCCESS_MARKER }') && builder.includes("printf '${SUCCESS_MARKER}\\n'")],
  ['Termux stages the PTY library with Android-readable mode 0644', builder.includes('chmod 0644 "${d}WORK/libcodespace_pty.so"')],
  ['verified PTY output is atomically staged without a Termux C++ runtime', /\.arm64-v8a-backup-/.test(builder) && /DEST_PHYSICAL/.test(builder) && /-nostdlib\+\+/.test(builder) && !/cp .*libc\+\+_shared/.test(builder)],
  ['manifest binds the source and PTY library with SHA-256 and verified dependencies', /sourceSha256/.test(builder) && /librarySha256/.test(builder) && !/libcxxSha256/.test(builder) && /verifiedNeededLibraries/.test(builder)],
  ['Gradle independently verifies ELF64 AArch64 dynamic symbols and DT_NEEDED dependencies', /ptyElfInfo/.test(gradle) && /section\.type == 11/.test(gradle) && /section\.type == 6/.test(gradle) && /neededLibraries/.test(gradle) && /actualNeeded == \(needed as Set<String>\)/.test(gradle) && /ptyElfHasRequiredSymbols/.test(gradle) && /machine == 183/.test(gradle) && /!info\.neededLibraries\.contains\('libc\+\+_shared\.so'\)/.test(gradle)],
  ['Gradle validates source and PTY hashes before accepting Termux output', /ptyTermuxArtifactValid/.test(gradle) && /manifest\.sourceSha256 == ptySha256\(ptyNativeSource\)/.test(gradle) && /manifest\.librarySha256 == ptySha256\(ptyTermuxPtyLibrary\)/.test(gradle) && !/libcxxSha256|ptyTermuxLibcxx/.test(gradle) && /info\.type == 3/.test(gradle)],
  ['Gradle preserves the app’s existing libc++ runtime when staging the Termux PTY library', /from ptySourceJniRoot/.test(gradle) && /exclude '\*\*\/libcodespace_pty\.so'/.test(gradle) && /app libc\+\+ runtime preserved/.test(gradle) && !/ptyTermuxLibcxx/.test(gradle)],
  ['legacy PTY helper remains for cleanup when neither NDK nor a verified Termux build exists', /legacyLibrary = new File\(ptySourceJniRoot/.test(gradle) && /interactive PTY remains unavailable/.test(gradle)],
  ['checked-in JNI source directory is not overwritten by the build task', /ptyGeneratedJniRoot/.test(gradle) && /delete\(ptyGeneratedJniRoot\)/.test(gradle) && !/delete\(ptySourceJniRoot\)/.test(gradle)],
  ['Termux-built outputs trigger Gradle staging before APK packaging', /inputs\.dir\(ptyTermuxJniRoot\)/.test(gradle) && /dependsOn\('prepareNodeMobileRuntime', 'prepareTerminalAssets', 'buildNativePtyAndroid'\)/.test(gradle)],
  ['Android tool bundle includes the no-runtime native build tool and no stale libc++ result field', bundle.includes('android_native_pty_build') && bundle.includes('/runtime/native-pty/build') && bundle.includes('app runtime preserved') && !bundle.includes('result.libcxx')],
  ['ELF64 .dynsym parser recognizes the real legacy AArch64 PTY binary and confirms its ABI is incomplete', !!legacyElf && legacyElf.type === 3 && legacyElf.machine === 183 && legacyElf.names.has('Java_com_codespace_android_NativePty_stopProcessGroup') && !legacyElf.names.has('Java_com_codespace_android_NativePty_startWithEnv') && !legacyElf.names.has('Java_com_codespace_android_NativePty_signal')],
  ['new source version is 51.25', /versionCode 31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Termux native PTY build checks passed`);
process.exitCode = failed ? 1 : 0;
