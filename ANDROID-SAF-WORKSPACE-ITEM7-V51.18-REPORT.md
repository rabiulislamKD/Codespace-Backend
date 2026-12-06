# CodeSpace Android — Item 7 SAF and workspace services report

**Source release:** `3.19.1-android-v51.18`  
**Version code:** `31888`  
**Baseline:** user-uploaded `CodeSpace-Android-Item6-Package-Compatibility-v51.17.zip`  
**Scope:** SAF cross-folder filesystem operations; audit of SAF SQLite/MCP and Git/SSH/worktree services.

## Baseline verification

- The uploaded v51.17 ZIP was opened and passed `unzip -t` with no archive errors.
- Source metadata was verified as v51.17 / versionCode 31887 before modification.
- Existing SAF execution mirror, OpenCode SAF mirror, Git/JGit and Termux Git bridge, MCP HTTP/stdio, and SQLite routes were inspected before changing code.

## Findings

### Cross-folder SAF operations

`MainActivity.safFsRename()` previously rejected every cross-folder move, even where a provider could create files/folders but did not implement native document move. This also prevented LSP resource rename operations across SAF directories.

### SAF execution model

SAF processes run in the app-private execution mirror, not directly on a `content://` URI. The existing sync-in/sync-out path uses a SHA-256 manifest and conflict checks. This architecture was retained; no second workspace abstraction was added.

### SQLite and MCP

- SQLite database tools are explicitly restricted to the app-private workspace. This is retained because SQLite may use open handles, WAL/journal sidecars and concurrent writes; syncing a live database file through the SAF mirror is not a safe substitute for a database-aware export/close lifecycle.
- MCP Streamable HTTP remains available subject to its existing HTTPS/loopback, endpoint validation and approval controls.
- MCP stdio remains restricted to the app-private workspace. A long-lived stdio server can continue modifying its working directory after the initial mirror sync, so enabling it on SAF without a persistent process-to-mirror synchronization lifecycle would risk lost or unsynchronized changes.

### Git, SSH and worktrees

- The SAF Git path uses the audited Termux Git bridge against a live shared-storage path, not the private execution mirror.
- The SAF command allowlist does not include fetch/pull/push. Those operations remain disabled for SAF; app-private Local JGit has separate HTTPS remote operations.
- SSH transport/credential handling and linked Git worktrees remain unsupported. The bridge intentionally refuses `.git` files for linked worktrees and currently expects a standard `.git` directory.
- These limits were not bypassed by adding a shell-based Git fallback.

## Implemented change

### Cross-folder SAF move fallback

Same-folder rename still calls the provider's native `DocumentFile.renameTo()`. For cross-folder moves, the existing approval-gated SAF rename route now:

1. Rejects workspace-root operations, unsafe paths, protected Git internals for LSP resource operations, destination collisions and moving a directory into its own descendant.
2. Enumerates children through `DocumentsContract` cursors rather than eagerly materializing an unbounded `DocumentFile.listFiles()` array.
3. Copies folders recursively with limits of 64 directory levels and 20,000 entries.
4. Copies files as streams, with a 64 MB per-file and 1 GB aggregate bound.
5. Reads each destination back and verifies SHA-256 and byte count before considering source cleanup.
6. Re-hashes each source file immediately before deletion and deletes source directories only when empty. Newly added/changed source content is therefore retained rather than silently removed.
7. Attempts reverse-order deletion of newly created destination documents if the copy stage fails. The original source is not deleted on a copy-stage failure.
8. Reports a clear error if provider deletion fails after the destination copy was verified; it does not pretend that the move completed.

No new runtime dependency or duplicate filesystem writer was introduced.

## Independent second review

A separate review of the changed path checked:

- approval remains required for both same-folder rename and cross-folder move;
- destination is created before source deletion;
- file content is streamed rather than loaded into one unbounded byte array;
- source input streams close if destination output creation fails;
- destination read-back is bounded per-file and in aggregate;
- provider enumeration has a cursor-time entry ceiling and rejects duplicate IDs/names;
- source content is checked again immediately before deletion;
- directories are deleted only when empty, preserving concurrent additions;
- copy failure attempts reverse-order destination cleanup;
- partial source cleanup failure is surfaced as an error with both locations retained for manual review;
- existing SAF execution mirror, package manager, browser, terminal, Node/Python and Git code paths were not replaced.

**Known provider limitation:** SAF does not expose an atomic compare-and-delete primitive. A very narrow race remains between the final source hash check and the provider's delete operation. A provider can also fail partway through recursive deletion, leaving duplicate copies. The code surfaces this rather than silently reporting success.

## Verification results

- Uploaded baseline archive integrity: passed (`unzip -t`).
- Root repository source verifiers: **51/51 passed**.
- SAF workspace verifier: **24/24 passed**.
- SAF execution verifier: **41/41 passed**.
- SAF Git verifier: **25/25 passed**.
- Android Local API verifier: **28/28 passed**.
- Focused regression suite (SAF Git, SAF safety, SAF export recovery, workspace initialization, Android Local adapter and LSP workspace-edit integration): **59/59 passed**.
- Version fixtures in the affected source verifiers and the LSP workspace-edit integration test were advanced to v51.18 / versionCode 31888.
- ZIP archive integrity was checked after packaging.

## Not verified in this environment

- No Android Gradle compile or APK build was run: a Gradle executable/wrapper and Android SDK platform were not available in this environment.
- No Kotlin/Android SDK compile of `MainActivity.kt` was performed.
- No emulator or physical Android device test was performed.
- No real SAF provider move was exercised against Android's DocumentsUI, Google Drive, Files, SD-card or OEM document providers.
- No live MCP stdio server, SQLite-on-SAF, Git network transport, SSH or linked-worktree test was performed.

This is a source-tested update, not an APK/device-certified release. Item 7 is **partially complete**: cross-folder SAF move is implemented at source level; SAF SQLite, SAF MCP stdio, SAF remote Git network operations, SSH and linked worktrees remain open work.
