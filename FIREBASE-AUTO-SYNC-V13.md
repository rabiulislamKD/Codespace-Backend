# Firebase automatic chat-history synchronization — v13

## User experience

There are no manual backup or restore buttons. Once Google/Firebase sign-in is active, CodeSpace automatically synchronizes chat history when the Android WebView is ready.

- Existing cloud history is restored and merged on startup.
- If no cloud history exists yet, the first snapshot is initialized from the device's fully hydrated IndexedDB store.
- Local chat changes schedule a cloud sync after a 3-second quiet period.
- Each later sync pulls the latest cloud snapshot, merges it with the current local sessions, and publishes the merged result. A cloud read failure never falls back to a local-only upload.
- Local-only chats are preserved. Matching sessions use the newer `updated` timestamp; ties prefer the longer message list.
- Pending updates are coalesced while a sync is running. Sign-out disables auto-backup and clears queued snapshots.

## Files changed

- `app/src/main/java/com/codespace/android/MainActivity.kt`
  - Starts account-scoped restore/initialization after the IDE WebView is ready and on foreground resume.
  - Performs pull → merge → push for subsequent automatic changes.
  - Queues the newest pending snapshot while a transfer is active.
  - Hides manual backup/restore actions from Firebase Connect.
  - Prevents delayed restore publication after the Firebase account changes.
- `codespace-core-3.18.4/src-js/01-core-helpers-state.js`
  - Notifies the auto-sync scheduler when session state is saved.
- `codespace-core-3.18.4/src-js/14-sessions.js`
  - Adds a 3-second debounced automatic export and suppresses recursive scheduling during a cloud import.
- `codespace-core-3.18.4/tests/firebase-chat-history.test.js`
  - Covers startup restore, first-backup initialization, automatic pull/merge/push, and removal of manual UI actions.
- Rebuilt desktop and Android JavaScript bundles.

## Verification

- Focused regression tests: 27 passed.
- Android source checks: SAF 23/23, Agent Bridge 18/18, Local Services 24/24, Android Runtimes 22/22, Browser Agent 12/12.
- All 32 canonical JavaScript modules and both generated bundles pass `node --check`.
- The Kotlin compiler was invoked as a parser check, but a standalone compile is not possible without Android/Firebase/Chaquopy dependencies. It reported unresolved project dependencies and no Kotlin parser/syntax errors.
- No Gradle wrapper or system Gradle is present in this source environment. No APK, live Firebase transfer, or physical-device test was produced.

## Existing Firebase prerequisites

Google sign-in must be configured, Cloud Storage enabled, and the supplied Firestore/Storage rules deployed in the Firebase project. The first device with the conversations to preserve must be signed in and online so it can initialize the cloud history. Later devices restore automatically after signing in to the same Firebase account.
