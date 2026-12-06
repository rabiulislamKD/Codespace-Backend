# CodeSpace Android v50.5 — Termux ARM64 PTY build path

## Why this exists

The v50.3 package still contained a legacy `libcodespace_pty.so` whose JNI exports did not match the current Kotlin `NativePty` declarations. The previous Gradle path could rebuild it with a desktop Android NDK, but CodeSpace Android Local did not provide that cross-toolchain.

v50.4 introduced a narrow Android-on-device build operation. v50.5 corrects the output-directory validation and success-marker mismatch discovered during a deeper audit, and makes the copied PTY library readable to the Android Gradle process. A further runtime-compatibility review also removes the Termux C++ runtime from the APK path, preserving the app’s existing shared runtime for Node. It invokes only Termux's existing `RUN_COMMAND` service with a fixed compiler script. It does not expose a generic shell command, install packages, run Gradle, or execute project-provided scripts.

## One-time Termux setup

1. In Termux, run `termux-setup-storage` and grant the requested Android storage permission.
2. Enable Termux external command execution in Termux settings (`allow-external-apps = true` in `~/.termux/termux.properties`), then restart Termux.
3. Install the compiler/verifier packages yourself if missing: `pkg update && pkg install clang llvm ndk-sysroot coreutils`.
4. In Android Settings, grant CodeSpace the Termux **RUN_COMMAND** permission.

Package versions and files are controlled by the Termux package manager. `ndk-sysroot` supplies the Android NDK headers and startup/link inputs, `clang` supplies `clang++`, and `llvm` supplies `llvm-nm` and `llvm-readelf`. The PTY JNI source intentionally uses only JNI and POSIX APIs (no STL, exceptions or RTTI) and is linked with `-nostdlib++`, so it does not require or copy Termux's C++ runtime into the APK. The build action never installs or updates packages automatically.

## Build sequence

1. Keep the CodeSpace Android source project in a direct shared-storage path that both apps can access (for example `/storage/emulated/0/Website`). An app-private SAF execution mirror is not reachable from Termux and is rejected.
2. Open that project as the CodeSpace Android Local workspace.
3. Run the `android_native_pty_build` tool. The app checks the native PTY ABI first and requests explicit local approval before compiling.
4. The fixed Termux script compiles only `app/src/main/cpp/native-pty.cpp` for `arm64-v8a`, Android API 26, using the Termux NDK sysroot's include and library directories and `-nostdlib++`. It verifies all nine JNI exports, the ELF machine type, and that the PTY library depends only on approved Android system libraries. It stages only `libcodespace_pty.so` plus a manifest with SHA-256 hashes under `app/src/main/termuxJniLibs/arm64-v8a`.
5. The Termux script places the PTY library in `app/src/main/termuxJniLibs/arm64-v8a`, normalizes it to mode `0644`, and emits the exact success marker expected by the Kotlin bridge. It does not replace the app’s existing `libc++_shared.so`, which remains the runtime used by the Node native libraries.
6. Run `android_apk_build` (debug). Gradle checks the source and PTY artifact hashes, ELF64/AArch64 type, the actual `.dynsym` table, and independently parses the ELF `.dynamic` `DT_NEEDED` entries to compare the real dependencies with the manifest before staging the PTY library under `build/generated` for APK packaging. The checked-in `jniLibs` folder is not modified.

## Constraints and verification

- Currently ARM64 (`arm64-v8a`) and Android API 26+ only.
- Requires Termux, the RUN_COMMAND permission, external commands enabled, shared-storage access, and the listed packages already installed.
- If any check fails, Gradle retains the legacy PTY helper solely for process-group cleanup; runtime PTY detection reports interactive PTY as unavailable rather than claiming success.
- Source-level tests can verify routing, validation, and Gradle staging. Runtime health checks now invoke all nine JNI methods using intentionally invalid descriptors/PIDs and check their expected error/no-op results without creating a PTY. Only a successful Termux compile, APK build, and on-device terminal test can confirm the full runtime path.
- This change does not claim to build an APK in workspaces where the Android Local APK builder or Android SDK/Gradle installation is unavailable.

## Final audit hardening

The final v50.5 source review also removed all STL usage from `native-pty.cpp`, so both Termux and desktop-NDK compilation use `-nostdlib++ -fno-exceptions -fno-rtti`. Gradle independently rejects a PTY library whose ELF `DT_NEEDED` table contains `libc++_shared.so`, including a checked-in or desktop-NDK-built binary. The existing app `libc++_shared.so` is kept for the Node native runtime and is never replaced by a Termux package binary. The Termux compile line explicitly adds `$PREFIX/include` and `$PREFIX/lib`, matching the layout used by `ndk-sysroot`.

A host Linux JNI integration check compiled the actual C++ source without a C++ shared runtime and exercised `forkpty`, interactive `/bin/sh`, command write/read, PTY resize, child exit status, and descriptor close. A separate fake-toolchain simulation exercised the generated Termux script with a project path containing spaces, confirmed output mode `0644`, and proved that a failed symbol check preserves a previously staged output. These checks are useful source-level/host validations, not a substitute for the real Termux compiler or Android device test.

## Verification performed in the editing environment

- Termux PTY builder checks: 31/31.
- Android PTY checks: 36/36.
- Android terminal checks: 19/19.
- Terminal Send-button checks: 9/9.
- Android Agent Bridge checks: 18/18.
- Terminal performance tests: 4/4.
- Kotlin builder compiled with local Android/JSON stubs; generated Termux shell passed `sh -n`.
- Android WebView bundle and modified JavaScript modules passed `node --check`.
- ZIP integrity verified after packaging.

Three broader historical suites still contain assertions that fail on the original v50.4 archive as well: the Phase 13 suite has two pre-existing Phase 12/CLI failures (10/12 pass after updating its PTY-source expectation); the Termux execution v39 check has one pre-existing stale `latch.await(timeoutMs)` assertion (17/18); and terminal background polling has one pre-existing standalone-terminal assertion (6/7). The PTY-source assertions were updated to validate the new POSIX environment construction rather than the removed STL buffer.

No Android NDK cross-build, Termux on-device compile, Gradle APK build, or physical-device terminal test was possible here. The native compiler step must still be run on the phone through Termux, followed by `android_apk_build` and an installed-device `echo TEST` check.
