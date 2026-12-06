# CodeSpace Android 3.18.4 — Toolchain repair verification

## Repairs made

- Moved Android AI `install_tool` schema and Local npm/PyPI install dispatch into canonical `src-js` modules, then regenerated the Android WebView bundle.
- Synchronized the Android app HTML and extra CSS back to canonical CodeSpace source. Wired the Android chat tool dock buttons to the existing folder/model/extension/tool/skill views.
- Restored browser agent functionality in canonical source modules before rebuilding: async/await page JavaScript with bounded timeout, console/result handling, extra Android Bridge key/hover/select/wait/download actions and nested-container scrolling.
- Kept Android NDK r27c (`27.2.12479018`) consistent with the existing Gradle pin and corrected the Node runtime verifier/documentation expectation.
- Kept `/system/bin/sh` as the guaranteed Android shell. Added a bundled GNU Bash 5.2.37 runtime for `arm64-v8a` and `x86_64`, verified asset installation, and system-linker launch for one-shot commands and PTY sessions.
- Updated PTY/terminal regression assertions for the dynamic shell path instead of assuming only the literal `/system/bin/sh` path.

## Verification results

- Core CodeSpace Node test suite: 127 passed, 0 failed.
- Android feature verifiers: 25/25 scripts passed, 521 source assertions passed.
- All Android source modules rebuilt into the generated WebView bundle; `node --check` passed.
- The previous browser bridge failure was resolved: 18/18 checks.
- PTY source checks: 29/29; terminal source checks: 18/18.
- Node runtime verifier: 50/50; Git: 22/22; LSP: 25/25; Python package manager: 28/28; AI tool installation: 15/15.
- ZIP archive integrity and source-sync checks are validated as part of packaging.

## Runtime boundaries and items not verified

- Bash is optional, not bundled; it requires an Android-compatible executable supplied by the user at the documented app-private path. This source update does not provide a Bash binary.
- Android Node is Node.js Mobile, not a system-wide `node`/`npm` installation. npm package management is constrained: lifecycle scripts and native add-ons are not supported, and package `.bin` wrappers are not generated.
- Python package installation supports verified universal `py3-none-any` wheels, not full pip/native wheels/source builds.
- Language servers must be installed/configured by the user; the host and client support tested LSP capabilities, but no language server is bundled.
- This environment has no Android SDK, Android NDK or Gradle executable configured. No APK compilation, install, device acceptance, live npm/PyPI install, or live LSP server session was performed.
- Static source verifiers do not prove device runtime behavior, ABI linking, WebView site compatibility, or every third-party package.
