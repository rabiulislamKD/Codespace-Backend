# CodeSpace Android v50.4 — Termux ARM64 PTY build path

## Why this exists

The v50.3 package still contained a legacy `libcodespace_pty.so` whose JNI exports did not match the current Kotlin `NativePty` declarations. The previous Gradle path could rebuild it with a desktop Android NDK, but CodeSpace Android Local did not provide that cross-toolchain.

v50.4 adds a narrow Android-on-device build operation. It invokes only Termux's existing `RUN_COMMAND` service with a fixed compiler script. It does not expose a generic shell command, install packages, run Gradle, or execute project-provided scripts.

## One-time Termux setup

1. In Termux, run `termux-setup-storage` and grant the requested Android storage permission.
2. Enable Termux external command execution in Termux settings (`allow-external-apps = true` in `~/.termux/termux.properties`), then restart Termux.
3. Install the compiler/verifier packages yourself if missing: `pkg update && pkg install clang llvm ndk-sysroot libc++ coreutils`.
4. In Android Settings, grant CodeSpace the Termux **RUN_COMMAND** permission.

Package versions and files are controlled by the Termux package manager. `ndk-sysroot` supplies Android NDK headers and libraries; `clang` uses the LLVM toolchain, and `libc++` supplies the C++ runtime. The build action never installs or updates these packages automatically.

## Build sequence

1. Keep the CodeSpace Android source project in a direct shared-storage path that both apps can access (for example `/storage/emulated/0/Website`). An app-private SAF execution mirror is not reachable from Termux and is rejected.
2. Open that project as the CodeSpace Android Local workspace.
3. Run the `android_native_pty_build` tool. The app checks the native PTY ABI first and requests explicit local approval before compiling.
4. The fixed Termux script compiles only `app/src/main/cpp/native-pty.cpp` for `arm64-v8a`, Android API 26. It verifies all nine JNI exports, the ELF machine type, and the allowed shared-library dependencies. It stages `libcodespace_pty.so`, the matching `libc++_shared.so`, and a manifest with SHA-256 hashes under `app/src/main/termuxJniLibs/arm64-v8a`.
5. Run `android_apk_build` (debug). Gradle checks the source hash, both artifact hashes, ELF64/AArch64 type, the actual `.dynsym` table, and independently parses each ELF `.dynamic` `DT_NEEDED` entry to compare the real dependencies with the manifest before staging the two libraries under `build/generated` for APK packaging. The checked-in `jniLibs` folder is not modified.

## Constraints and verification

- Currently ARM64 (`arm64-v8a`) and Android API 26+ only.
- Requires Termux, the RUN_COMMAND permission, external commands enabled, shared-storage access, and the listed packages already installed.
- If any check fails, Gradle retains the legacy PTY helper solely for process-group cleanup; runtime PTY detection reports interactive PTY as unavailable rather than claiming success.
- Source-level tests can verify routing, validation, and Gradle staging. Only a successful Termux compile, APK build, and on-device terminal test can confirm the full runtime path.
- This change does not claim to build an APK in workspaces where the Android Local APK builder or Android SDK/Gradle installation is unavailable.
