# CodeSpace Android Project Audit — 3.18.5

Date: 2026-11-13
Scope: Uploaded `CodeSpace-3.18.5-Bash-Runtime-Source-Fix.zip` (319 files).

## Fix applied

- Fixed `scripts/build-bash-android.sh` host portability: it now selects an installed NDK host toolchain for Linux/macOS architectures rather than assuming Linux x86_64 with a macOS x86_64 fallback.
- Added portable checksum helpers: GNU `md5sum`/`sha256sum` or BSD/macOS `md5`/`shasum` are supported.
- Updated `verify-android-bash-runtime.cjs` to validate the portable checksum implementation.

## Automated results

- 27 Android feature/source verification scripts: **549/549 checks passed**.
- Core Node test suite: **127/127 tests passed**.
- JavaScript/CommonJS syntax: **118/118 files passed**.
- JSON/webmanifest parsing: **5/5 passed**.
- XML parsing: **2/2 passed**.
- Bash build script syntax (`bash -n`): **passed**.

Feature coverage in the 27 source suites includes agent bridge, AI tool install, Bash, binary/APK configuration, browser agent and DevTools, checkpoints, editor/debugger, extension host, Git, local API/services, LSP, Node runtime/packages/DAP/Inspector, PTY/terminal/shells, Python packages, SAF workspace and touch interactions.

## Not verified in this environment

- No Android SDK/NDK or Gradle executable/wrapper is present, so no APK was compiled.
- No physical Android device/emulator is attached, so Bash, PTY, Node, Python, browser, LSP and permissions have not been runtime-tested on-device.
- The GNU Bash binary is generated at build time; it is not included in this source ZIP.
- One historical end-to-end verifier (`codespace-core-3.18.4/verify-3.18.4-fixes.cjs`) did not complete within the audit timeout; it requires separate investigation. This is not counted as passing.

## Release status

Source-level audit and the portability fix are complete. Do not label this APK/device verified until an NDK build and real-device smoke tests pass.
