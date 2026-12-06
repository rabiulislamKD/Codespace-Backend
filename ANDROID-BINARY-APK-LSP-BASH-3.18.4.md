# CodeSpace Android binary, APK and LSP update — 3.18.4

## Implemented in this source update

- Fixed `/fs/write` to accept Base64 binary uploads as raw bytes for both app-private Local and SAF workspaces. Text and binary payloads are mutually exclusive, Base64 is validated, binary payloads are capped at 8 MiB per request, and the existing 250 MiB Local workspace quota is enforced.
- Updated the Android explorer uploader to classify APK/AAB/AAR/DEX and common archive/media/binary extensions as binary and to match the 8 MiB native limit.
- Added AI tools `inspect_apk` (read-only) and `extract_apk` (approval-gated).
- APK inspection uses Android PackageManager to return package/version/SDK/permission/activity metadata plus ZIP entry and DEX inventory.
- APK extraction rejects absolute/traversal paths, caps the number of entries and expansion sizes, checks the workspace quota, and never executes extracted content.
- Corrected LSP baseline setup so valid custom configurations survive while stale/missing/unsafe executable entries are removed and can be re-created. This prevents a dead custom config row from suppressing baseline setup.
- Rebuilt the Android browser bundle from canonical `src-js` modules.

## Important capability boundaries

- **Bash runtime build is now integrated.** GNU Bash 5.2.37 is cross-compiled against Android Bionic for `arm64-v8a` and `x86_64` during `preBuild`, packaged as APK assets, SHA-256 verified and installed into app-private runtime storage. Bash is started through `/system/bin/linker64`; `/system/bin/sh` remains the fallback. The APK still must be built with Android NDK r27+ and tested on physical devices before release certification.
- **APK decompilation is not complete.** The new tools inspect manifest metadata and safely extract APK contents, including DEX files. They do not translate DEX bytecode into Java/Kotlin source. That requires a compatible JADX/APKTool runtime; this source package does not bundle or install one.
- Binary upload through the current single-request browser bridge is limited to 8 MiB. Larger APKs require a chunked upload path or another import route; do not assume arbitrary-size uploads are supported.
- APK inspection/extraction currently requires the app-private Local workspace. SAF is supported for raw binary writes, not APK analysis.
- These are source changes. An Android APK build and on-device execution have not been verified in this environment.

## Verification performed

- `verify-android*.cjs`: source verifiers are run for the Bash build integration, PTY, shell selection, and binary/APK bridge.
- Android browser bundle: `node --check` passed.
- Android LSP source setup verifier: 20/20 passed.
- Android LSP process/protocol verifier: 25/25 passed.
- Android shell source verifier: 14/14 passed (this validates shell selection and Bash gating, not a bundled Bash runtime).
- Gradle/Android SDK build: not run; Gradle and an Android SDK build environment were unavailable.
- Device test, actual npm registry install, real language-server session, and JADX decompilation: not run.
