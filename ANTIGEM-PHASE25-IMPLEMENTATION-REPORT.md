# AntiGem Phase 25 — Workspace Data-Safety Repairs

## Scope

Phase 25 addresses the highest-risk workspace data-integrity defects identified in the Phase 24 source audit. Existing UI, navigation, chat composer, and CodeSpace visual assets are unchanged.

## Changes

### 1. SAF mirror refresh is now incremental

`app/src/main/java/com/codespace/android/AndroidOpenCodeWorkspace.kt`

- Removed destructive `root.deleteRecursively()` mirror rebuild.
- Refresh now reads the selected SAF tree and updates individual mirror files.
- Hidden project files are included; only the private `.opencode-sync.json` manifest is excluded.
- Existing mirror edits that differ from the last trusted baseline are preserved and reported as conflicts.
- SAF files that cannot be read and directories that cannot be enumerated are reported instead of silently skipped.
- SAF-side deletions preserve the mirror copy and retain the baseline as a tombstone so an unchanged mirror copy is not automatically re-created in SAF.

### 2. Sync-back refuses unverified overwrites

- An existing SAF file must be readable and its SHA-256 must match the recorded baseline before it can be overwritten.
- A null input/output stream is treated as failure, not success.
- Existing directories and changed files are reported as conflicts.
- New OpenCode-created files are exported only when the corresponding SAF path is confirmed absent. An untracked mirror file never overwrites an existing SAF entry.
- Successful writes update the baseline manifest to prevent unnecessary repeat writes.

### 3. Manifest and path validation

- Corrupt manifests now stop synchronization rather than being silently treated as empty.
- Manifest entries must contain safe relative paths and 64-character SHA-256 hashes.
- Manifest writes use a temporary file and replacement.
- Relative paths reject absolute paths, traversal segments, empty segments, and NUL characters.

### 4. Multi-file edit rollback

`MainActivity.kt` — `localFsEditBatch()`

- Rejects duplicate paths in a single edit batch.
- Rejects batches with no valid edits.
- Retains original contents before applying changes.
- If a later write fails, attempts to restore all earlier files in reverse order and returns explicit rollback status and per-file rollback errors.

## Validation

- Android bridge and parity tests: passed.
- Phase 24 app E2E suite: 19 passed, 2 failed for a known environment dependency (`/mnt/data/antigem-upstream` is not included in the supplied source archive); the nested Phase 23 child suite fails for the same missing dependency.
- Android Gradle build: not run. The supplied archive has no Gradle wrapper and this environment has no Android SDK/Gradle installation. Therefore Kotlin compilation and APK generation remain unverified.
- Physical Android/SAF provider acceptance tests: not run in this environment.

## Remaining work

- Native authorization enforcement for direct local API operations (Phase 26).
- Full transactional SAF batch writes across provider failures.
- Device acceptance tests covering hidden files, conflicts, new files, deletions, revoked grants, and app restarts.
