# CodeSpace Android v47.7 — Chat Composer and Google Sign-In Audit

## Scope

This patch is based on the original CodeSpace Android v47.7 source archive. Existing application identity, desktop pairing flow, and UI styling are retained. It changes the extra-message queue behavior, places a full-width extra-message editor above the main composer input, and improves diagnostics for Google Credential Manager setup errors.

## Chat composer changes

- Every message captured while an AI run is active is stored with `approved: false`.
- The queue flusher refuses to dispatch an item unless that item has explicit Send Now approval.
- The Send Now button explicitly approves queued messages. If the current model run is still active, the approved message waits and starts after the current run becomes idle; it is not sent concurrently into the same session.
- Editing the extra-message draft revokes its approval, so changed text needs a new Send Now action.
- Stop clears the pending queue before aborting the active run. Finishing or stopping the model does not authorize unapproved messages.
- The extra-message textarea occupies the full chat composer width in a separate row above the original main input. The original main Send/Stop control remains in place.

## Android bundle preservation

The Android runtime bundle was regenerated with the repository's `build-android-web-bundle.cjs` from all 32 numbered source modules. It retains the Android-specific `wsBuildTabContext`, `wsImportTabContext`, and `uwb-connector.js` integration. The separate desktop/core `js/app.js` bundle was rebuilt independently; it was not copied over the Android runtime bundle.

## Google sign-in diagnosis

The supplied `app/google-services.json` identifies Firebase project `codespace-d9c7a` and Android package `com.codespace.android`. It contains a Web OAuth client (`client_type: 3`) but no Android OAuth client (`client_type: 1`). The Android native flow reads `R.string.default_web_client_id` and passes it to `GetGoogleIdOption.Builder().setServerClientId(...)`, which is the Web client ID usage required by Firebase's current Android Credential Manager guide.

When Credential Manager reports `[28444] Developer console is not set up correctly`, the app now shows and can copy:

- installed package name;
- Firebase project ID;
- configured Web OAuth client ID;
- SHA-1 and SHA-256 of the certificate signing the installed APK.

This is an app-side diagnostic improvement, not a remote Firebase Console change. The Firebase project must still have Google Authentication enabled and an Android OAuth client registered for package `com.codespace.android` and the SHA-1 of the exact installed build. The Web OAuth client must be the Web application client in that same Google Cloud project. After updating Firebase, replace `app/google-services.json`, rebuild, and reinstall. Debug, local release, and Play App Signing certificates can differ and may each need registration.

## Validation performed

- Android runtime JS bundle build succeeded from 32 source modules.
- Desktop/core JS bundle build succeeded separately.
- `node --check` succeeded for both generated JavaScript bundles.
- Focused retest after re-opening the delivered ZIP: 93 checks passed across six queue, composer, Android bridge, Firebase authentication, and Phase 26 regression test files. An additional VM runtime test exercises setBusy(false), Send Now while a turn is active, dispatch after that turn ends, and Stop clearing an approved pending message. Android bundle rebuild is byte-for-byte reproducible from the 32 modular sources; node --check passes for both Android and desktop bundles. The complete npm test suite was attempted but exceeded the execution time limit, so it is not claimed as fully passing.
- Android APK build and on-device validation were not performed: this source archive has no Gradle wrapper, and the environment has no configured Android SDK or Gradle executable. Install and test a newly built APK in Android Studio/AndroidIDE before production use.
