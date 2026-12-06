# CodeSpace Android — Firebase chat-history backup and restore

## What this source update adds

The Android **File → Firebase Connect** action now starts account-scoped automatic history synchronization after Google sign-in and WebView startup. There are no manual backup or restore menu actions.

- On startup, the app checks the signed-in Firebase account. If a cloud snapshot exists, it downloads, verifies, and merges it into local history. If no snapshot exists, it creates the account's first snapshot from the fully hydrated local IndexedDB history.
- After successful initialization, local chat changes are debounced for three seconds before synchronization.
- Each automatic update pulls the latest cloud snapshot, merges it with local history, then publishes the merged result. This avoids blindly replacing cloud-only conversations with a stale local snapshot.
- Pending local updates are coalesced while a transfer is in progress. Failed cloud reads never trigger an upload, preventing a network error from being mistaken for an empty cloud history.

The cloud data is scoped to `users/{Firebase Auth UID}/...`. Pairing with Desktop is not required for backup or restore; the same Firebase account is required. The earlier Firebase integration in this source only handled authentication and device pairing; it did not create chat-history backups. Therefore, the first usable cloud restore requires a successful backup from a device that currently has the conversations you need. This change cannot reconstruct history that was never uploaded.

## Storage layout

- Cloud Storage object: `users/{uid}/chat-history/snapshots/{timestamp}-{deviceId}.json.gz`
- Firestore pointer: `users/{uid}/chatHistory/current`

The Firestore document stores the schema version, object path, snapshot timestamp, device ID, session count, compressed/uncompressed byte counts, and SHA-256 checksum. Conversation bodies are kept in Cloud Storage rather than a Firestore document, avoiding Firestore's per-document size limit.

Only the newest published snapshot is referenced by Firestore. When a newer upload publishes successfully, the previous referenced object is deleted. A failed/interrupted upload can leave an unreferenced orphan object; no automatic bucket-wide cleanup job is included.

## Merge behavior / data protection

Restore is a non-destructive merge:

1. A session absent locally is added.
2. For a matching session ID, the version with the newer `updated` timestamp wins.
3. If timestamps match, the version with more messages wins.
4. Local sessions absent from Firebase are never deleted.
5. A non-empty locally active chat stays selected. When the local current chat is empty, the cloud active chat is selected where possible.
6. Automatic restore is rejected while a chat turn is running; local auto-backup is armed only after the initial restore/backup has completed successfully.
7. Every export waits for successful full IndexedDB hydration. If IndexedDB history could not be read, the app refuses to upload the capped localStorage fallback as though it were complete.
8. Malformed cloud conversations/messages are skipped; legacy local sessions are retained even when they contain older incomplete message records.
9. A cloud read failure never falls back to uploading local data. Automatic synchronization retries on a later foreground/startup event.
10. Sign-out disables automatic backup and clears queued pending snapshots.

The snapshot excludes message-level inline `image` / `images` blobs, matching the existing local/server session-stripping behavior. Text messages and session data remain included. Provider API keys and app settings are not part of the history snapshot.

## Limits

- Maximum uncompressed snapshot: 12 MiB.
- Maximum compressed Storage object: 10 MiB.
- Maximum sessions per snapshot: 2,000.
- Restore verifies both the declared uncompressed byte count and SHA-256 before importing.

A very large history must be split/reduced before backup; the app reports the size limit rather than silently trimming conversations. Compression and upload preparation run away from the WebView UI/bridge thread.

## Firebase Console setup required

This archive cannot change Firebase Console settings or deploy rules remotely. In the `codespace-d9c7a` project:

1. Confirm Firebase Authentication's Google provider is enabled and the Android app's SHA-1/SHA-256 signing fingerprints are registered.
2. Enable Cloud Storage and confirm the bucket is the one named in `app/google-services.json` (`codespace-d9c7a.firebasestorage.app`).
3. Merge and deploy `firebase/firestore.pairing.rules` with your existing Firestore rules. Do not replace unrelated application rules blindly; overlapping Firestore `allow` rules are OR-combined.
4. Deploy `firebase/storage.chat-history.rules` as the Cloud Storage rules for that bucket. These rules restrict read/write access to the authenticated UID matching the object path.
5. Rebuild and install the Android app. Sign in using the same Google account on every device. The first device with the wanted history initializes the cloud snapshot; subsequent devices restore it automatically.

If Storage is not enabled, the app will show the Firebase Storage error returned by the SDK; Google sign-in alone does not mean Cloud Storage is provisioned.

## Desktop compatibility

The supplied source archive contains the Android source but not the CodeSpace Desktop application source. This update therefore implements and verifies the Android backup/restore client only. A Desktop client must implement the same Cloud Storage object and Firestore pointer contract before Desktop can back up or restore this snapshot format. The existing Desktop pairing protocol is separate from history synchronization.

## Verification boundary

The JS session merge algorithm and source-level Android/Firebase automatic-sync wiring have automated tests. No live Firebase account was signed into, no Cloud Storage object was uploaded/downloaded, and no remote rules were deployed from this environment. An Android Gradle/APK build and on-device automatic restore/sync test also remain required.
