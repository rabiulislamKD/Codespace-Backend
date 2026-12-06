# CodeSpace Android v47.7 — source audit and bug-fix report

## Audit baseline

- Source archive: `CodeSpace-Firebase-Google-Auth-Pairing-Stage2.zip`
- Android package: `com.codespace.android`
- Version: `3.19.1-android-v47.7` (`versionCode` 31857)
- Device target noted in the project reports: Infinix X6881, Android 14, arm64-v8a
- UI: no redesign or layout changes were made

## Bugs fixed

### 1. OpenCode cancellation could be reported as unverified after the process had stopped

`AndroidOpenCodeRuntime.cancel()` previously treated only a missing `/proc/<pid>` directory as proof of termination. Android/Linux may retain a zombie (`Z`) or exited (`X`) process entry briefly after the process is no longer executing. The diagnostic classifier already correctly classified those states as `DEAD`, but cancellation did not use that classification. Cancellation now accepts a known `DEAD` process state as verified termination. The host process-tree regression helper was updated to distinguish a zombie from a running process.

### 2. Canceled browser downloads retained a stale pending URL

The `REQ_SAVE` result handler previously cleared `pendingDownloadUrl` only when the save picker returned a successful URI. Canceling the picker left the URL in the Activity. The handler now clears the one-shot URL for both success and cancellation, validates the result URI, and reports a missing output stream instead of silently reporting success.

### 3. Canceled screenshots retained a potentially large Base64 payload

The `REQ_SCREENSHOT` result handler previously cleared `pendingScreenshot` only after a successful save. Canceling could retain a large image string in memory. The handler now clears it whenever the picker returns and writes the selected image on the background executor, with explicit error handling for an unavailable output stream.

### 4. Activity teardown now clears temporary save state

The Activity clears the pending download URL and screenshot payload during `onDestroy()` as a final lifecycle cleanup.

### 5. Updated an obsolete regression-test expectation

The Phase 26 preservation test expected the UI source and generated bundle to be byte-identical to the pre-Firebase source. That expectation conflicted with the intentionally added Firebase Connect menu command. It now permits only the additive menu source and its generated bundle; all other UI, styles, resources and manifest hashes remain constrained by the fixture.

## Verification

- 56 Node test files run individually: 530 tests total, 528 passed, 2 skipped, 0 failed.
- Android-specific tests include pairing, local bridge, native streaming, process lifecycle and save-picker regression tests.
- Android verifier scripts: 27 passed, 0 failed.
- JavaScript syntax checks: 140 files passed.
- Android XML parsing: 5 files passed.
- ZIP integrity is checked separately when this package is created.

The aggregate `npm test` invocation did not terminate cleanly after printing a partial result in this environment, so the complete test set was run file-by-file in isolated processes. This avoided conflating the aggregate runner's lingering process with test failures.

## Not verified in this environment

- No Android Gradle build or APK was produced. This environment has no Android SDK / Android Gradle Build Tools and the supplied source archive has no Gradle wrapper. A full Android build must be run in AndroidIDE-Rv2 or another environment with the required SDK and Gradle distribution.
- No install/run test was performed on the Infinix X6881 device.
- No live Firebase Authentication/Firestore pairing session was executed.

## Firebase Google sign-in setup note

The bundled `app/google-services.json` identifies project `codespace-d9c7a` and package `com.codespace.android`; it currently contains a Web OAuth client but no Android OAuth client entry. Register the signing certificate SHA-1 and SHA-256 for the exact APK signing key under Firebase Project Settings → Android app, then download and replace `app/google-services.json` before testing Google sign-in. Do not use a different key's fingerprint.

## Changed source and tests

- `app/src/main/java/com/codespace/android/MainActivity.kt`
- `app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt`
- `codespace-core-3.18.4/tests/antigem-phase26-native-permission.test.js`
- `codespace-core-3.18.4/tests/opencode-silent-execution-v47.test.js`
- `codespace-core-3.18.4/tests/android-save-picker-cleanup.test.js` (new)
