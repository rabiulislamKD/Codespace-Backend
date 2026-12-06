# CodeSpace v26 — SAF Execution Mirror Transfer Safety Review

## Review of the previous SAF implementation
The SHA-256 baseline and compare-before-write rules in `AndroidSafExecutionWorkspace` remain intact. They protect local edits during import and prevent export from overwriting SAF changes made since the baseline. Automatic deletion propagation remains disabled.

The review found that several transfer paths trusted `DocumentFile.length()` or called `readBytes()` before checking the configured limit. Provider-reported lengths can be stale or unknown, and the old export path could allocate an oversized local file before rejecting it. Recursive import also lacked explicit depth and total-entry limits.

## v26 changes
- Added a bounded streaming reader that enforces the byte limit using bytes actually read.
- Applied the reader to SAF imports, local mirror hashing, export input, SAF compare reads, write verification, and rollback verification.
- Enforced the aggregate 1 GB import budget using actual incoming bytes, not only provider metadata.
- Added maximum directory depth (64) and enumerated-entry count (100,000) guards during SAF import.
- Limited export file enumeration to at most 20,001 collected entries before rejecting an over-limit workspace.
- Kept existing SHA-256 conflict detection, read-back verification, rollback, path checks, and no-auto-delete behavior.

## Verification performed
- `node verify-android-saf-execution.cjs` — 29/29.
- `node verify-android-saf-workspace.cjs` — 16/16.
- `node verify-android-terminal.cjs` — 19/19.
- `node verify-android-node-runtime.cjs` — 50/50.
- `node verify-android-local-services.cjs` — 26/26.
- `node codespace-core-3.18.4/verify-bridge.cjs` — 89/89.
- `node verify-android-git.cjs` — 25/25.
- `node --test codespace-core-3.18.4/tests/antigem-phase25-saf-safety.test.js codespace-core-3.18.4/tests/workspace-initialization.test.js` — 7/7 tests; workspace initialization suite reported 16/16 checks.
- `node --check verify-android-saf-execution.cjs` — passed.
- ZIP integrity check — passed.

## Limitations
These are source/verifier and Node test results, not an Android runtime integration test. No Gradle wrapper/build was available in the package, so no Kotlin compilation, APK build, or physical SAF-provider/device test was performed. `DocumentFile.listFiles()` may itself materialize a provider's immediate child list before the new traversal counter can reject an exceptionally large single directory. A future cursor-based `DocumentsContract` enumerator would be needed to bound that provider-side allocation as well.
