# CodeSpace Android — Item 7 SAF SQLite Workspace Services (v51.19)

## Scope

This update extends the existing Android Local SQLite service to SAF-selected workspaces. SQLite does not open `content://` documents directly. The selected SAF workspace is imported into CodeSpace's existing app-private execution mirror, SQLite operates on that POSIX file copy, and committed changes are exported through the existing compare-before-write SAF synchronization path.

## Source changes

- `/database/list`, `/database/open`, `/database/query`, `/database/schema`, and `/database/close` now use SAF-aware lifecycle handlers.
- The Android capability response now advertises `sqliteDatabase=true` for SAF workspaces and reports `sqliteDatabaseSafMirror` so the client can distinguish the execution model.
- SAF database files are limited to 64 MB, matching the existing SAF mirror's 64 MB per-file transfer limit. The app-private Local workspace retains its previous 128 MB limit.
- Creating a SAF database is not reported as successful until the empty database has been closed and exported.
- Read-only queries operate against the open mirror database. After a write query, CodeSpace checkpoints and closes SQLite, exports via compare-before-write SAF sync, and reopens the database only if export succeeds.
- If export conflicts, the updated database remains in the private mirror and the handle remains closed. The response includes `workspaceSync`, `databaseClosed`, `databaseReopened`, and a sync warning where applicable. The SAF copy is not overwritten.
- Closing a SAF database exports pending mirror changes and returns explicit `syncOk` status.
- Only one SAF database handle may be open at a time. Starting another SAF execution or background mirror sync is blocked while a database handle is open.
- Non-empty WAL/SHM sidecars are rejected on open. After close, remaining non-empty WAL/SHM/journal sidecars prevent export rather than risking an inconsistent database copy.
- SQLite open/query/close/schema operations are serialized. Failed closes do not silently discard the tracked database handle. Close bypasses the pre-query size check so an over-limit database can still be closed before SAF sync refuses the oversized export.
- Existing SQL statement restrictions, result bounds, and explicit approval for writes are retained.

## Independent second review

A separate review checked:

1. SAF path confinement still comes from the existing mirror root and canonical `.codespace-data` database path.
2. The 64 MB SAF database limit matches the mirror's per-file transfer bound; the 128 MB Local-workspace limit is unchanged.
3. Database writes are not exported while SQLite is open; checkpoint/close precedes sync-out.
4. Compare-before-write conflict handling preserves divergent SAF content and leaves the mirror database available for recovery rather than reopening a conflicting copy.
5. Other SAF process execution and background sync cannot race an open SQLite handle.
6. WAL/SHM/journal sidecars are not silently treated as a consistent single-file database.
7. Oversized files can still be closed; the later bounded SAF export fails safely instead of leaving a live SQLite handle stuck open.
8. SQL write approval and one-statement restrictions remain in place.
9. The agent capability flag now exposes SQLite tools in SAF mode; without this, the native routes would have remained unreachable from the tool list.

## Verification results

- Root source verifiers: **52/52 passed**.
- New SAF SQLite source verifier: **17/17 passed**.
- Focused Node regression tests: **49 passed, 0 failed** across SAF safety, SAF export recovery, Termux SAF Git policy, and LSP workspace-edit integration.
- ZIP integrity: checked after packaging.

These are source-level/static and focused Node tests. They do not prove the Android SQLite/SAF lifecycle works on every document provider.

## Limitations and validation not performed

- No Gradle executable, Gradle wrapper, Android SDK, `android.jar`, or `adb` was available in this environment. Kotlin/Android compilation and APK packaging were not performed.
- No emulator or physical-device test was performed.
- No live SAF provider test was performed. Document providers vary in rename, create, write, and persistence behavior.
- SAF SQLite runs in the app-private execution mirror; it is not direct SQLite access to a `content://` URI.
- SAF database size is limited to 64 MB. Larger databases remain unsupported in SAF mode.
- If the app is force-killed in the narrow interval after a SQLite transaction commits but before the close-and-export step completes, the private mirror may contain the newer database while SAF has not yet received it. This update does not claim crash-atomic transactions across SQLite and arbitrary SAF providers.
- If sync reports a conflict, resolve the conflicting SAF file before retrying export. The service deliberately does not overwrite newer SAF content.
- Item 7 is still partial: SAF MCP stdio, remote Git fetch/pull/push, SSH workflows, and linked worktrees remain outside this update.

## Release identity

- Version name: `3.19.1-android-v51.19`
- Version code: `31889`
- Baseline: CodeSpace v51.18 Item 7 source ZIP
- No new runtime dependency was added.
