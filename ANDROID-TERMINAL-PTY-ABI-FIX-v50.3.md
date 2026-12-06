# CodeSpace Android v50.3 — Terminal PTY ABI build repair

## Root cause

The v50.2 source contained a checked-in `libcodespace_pty.so` whose exported JNI table did not match the paired Kotlin/C++ sources. The binary exported the old `NativePty.start` entry point, while `NativePty.kt` calls `startWithEnv` and also requires `signal`. The prior runtime health check called `resize(-1, ...)` and ignored its negative errno return, so it could report a broken library as available.

## Changes

- Added a staged Gradle build for the PTY library. Checked-in native libraries are copied under `app/build/generated/pty-native/jni`; the source tree is never mutated by APK builds.
- Added Gradle task `:app:buildNativePtyAndroid`, which uses Android NDK r27c's `aarch64-linux-android26-clang++` to compile `app/src/main/cpp/native-pty.cpp` into the staged `arm64-v8a/libcodespace_pty.so`.
- `preBuild` and JNI merge tasks depend on the staging/build task, and the Android JNI source set packages the staged directory plus generated Node runtime libraries.
- Gradle uses NDK `llvm-nm --dynamic --defined-only` to verify the actual dynamic symbol table contains all nine JNI exports required by `NativePty.kt`; text matches in ELF strings are not accepted as proof. The new binary is replaced only after this check passes.
- If NDK r27c is not available, the task stages the legacy library for its still-used `stopProcessGroup` helper and emits a warning. The application reports interactive PTY as unavailable; terminal start returns an actionable diagnostic instead of a late `UnsatisfiedLinkError`.
- Replaced the invalid `resize(-1)` health check with safe ABI probes for `startWithEnv` and `signal`. The start probe passes invalid empty paths and must return `{-1, -1, EINVAL}`, so it does not start a process.
- Corrected runtime/diagnostic capability fields to report actual PTY availability.

## Build

On a supported Linux x86-64, macOS x86-64/ARM64, or Windows x86-64 host with Android NDK 27.2.12479018 (r27c) installed:

```sh
export ANDROID_NDK_HOME=/path/to/android-ndk-r27c
gradle :app:buildNativePtyAndroid
gradle :app:assembleDebug
```

Alternatively, install NDK 27.2.12479018 under `$ANDROID_SDK_ROOT/ndk/27.2.12479018`. The Gradle task also checks that standard SDK location. The current task does not support an Android ARM64 device as the NDK build host; it needs one of the desktop host toolchains listed above. On unsupported build hosts, the task stages the legacy helper and the app reports interactive PTY unavailable. The old binary remains only for process-group cleanup; its obsolete `start` export is not used.

After building, inspect `app/build/generated/pty-native/jni/arm64-v8a/libcodespace_pty.so` (its nine required methods must appear in the dynamic symbol table) and install the newly built APK. On-device checks still required:

1. Confirm runtime diagnostics report `native_pty: AVAILABLE`.
2. Open the terminal and run `echo PTY_OK`.
3. Run `pwd`, `printf 'line1\nline2\n'`, then `sleep 5` and verify Ctrl-C interrupts it.
4. Resize the terminal and verify the new dimensions are reflected.
5. Repeat in an SAF workspace and confirm the private execution mirror syncs back without conflicts.

## Verification performed in this workspace

- `verify-terminal-send-button.cjs`: 9/9 passed.
- `verify-android-terminal.cjs`: 19/19 passed.
- `verify-android-pty.cjs`: 36/36 passed.
- `terminal-tool-performance.test.js`: 4/4 passed.
- Android WebView terminal JavaScript syntax checks: passed for both terminal and composer bundles.
- `NativePty.kt`: compiled with the installed Kotlin compiler.
- `native-pty.cpp`: host C++ syntax check passed.
- Host Linux JNI integration test passed: ABI probes, `forkpty`, UTF-8 input/output, resize, and child exit code 23.
- Two unrelated broader checks remain failing exactly as on the unmodified v50.2 baseline: terminal background polling is 6/7, and AntiGem Phase 13 parity is 10/12. Their failures are stale assertions outside the touched terminal PTY files.

## Verification boundary

The current editing environment has no Android NDK or Android Gradle build toolchain, so it could not compile the shared library, build an APK, or run device-level PTY checks. Source-level verification can establish that the build task and runtime ABI guard are correctly wired, but it cannot claim that the generated native library executes on the user's device.
