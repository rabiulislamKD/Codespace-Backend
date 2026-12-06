# CodeSpace Android Bash runtime — 3.18.5

## Runtime implementation

- GNU Bash 5.2.37 is cross-compiled against Android Bionic for `arm64-v8a` and `x86_64`.
- The APK build runs `scripts/build-bash-android.sh` through the `prepareBashRuntime` task before `preBuild`.
- The build downloads the official GNU source archive and verifies its pinned MD5 before extraction.
- The resulting executable is packaged under `codespace-runtime/bash/<abi>/bash` with a SHA-256 sidecar.
- `AndroidBashRuntime` selects `Build.SUPPORTED_ABIS`, verifies the asset SHA-256, copies it atomically to app-private storage, and marks it executable.
- Bash command execution and PTY sessions invoke `/system/bin/linker64` with the Bash executable path. This is required because Android 10+ restricts direct execution of app-data files.
- `/system/bin/sh` remains the guaranteed fallback. Bash is not exposed when the matching verified runtime is unavailable.

## Build requirements

- Android Gradle Plugin 8.7.3 and the project-pinned Android NDK `27.2.12479018`.
- Linux or macOS build host with Bash, `curl`, `tar`, `make`, `md5sum`, `sha256sum`, and `file`.
- Network access to `ftp.gnu.org` on the first build. The archive is cached under `app/build/tmp/bash-android/download`.
- Build normally with `./gradlew :app:assembleDebug` or the corresponding Android Studio build task. The runtime build is attached to `preBuild`.

## Verification

Run from the Android project root:

```bash
node verify-android-bash-runtime.cjs
node verify-android-terminal.cjs
node verify-android-shells.cjs
bash -n scripts/build-bash-android.sh
```

The source verifiers do not replace a real NDK build or on-device tests. Before release, install the APK on both an ARM64 device and an x86_64 emulator and verify `bash --version`, `[[ ... ]]`, arrays, functions, pipelines, command substitution, Ctrl-C, terminal resize, and process exit status.
