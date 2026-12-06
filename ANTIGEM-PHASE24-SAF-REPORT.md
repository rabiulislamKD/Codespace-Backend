# Phase 24 — SAF / Workspace Report

## 1. Repair: workspace split-brain

`AndroidOpenCodeWorkspace.resolve()` previously preferred a persisted `workspace_dir` even when a SAF `workspace_tree_uri` was also present. The UI reports `kind:"saf"` from the tree URI, while the CLI ran against the stale device folder. Phase 24 now treats the SAF tree as authoritative and only falls back to `workspace_dir` when no tree URI exists.

## 2. Existing SAF behavior (source-verified)

- Picker: `ACTION_OPEN_DOCUMENT_TREE` with persistable read/write grants; `takePersistableUriPermission()` stores `workspace_tree_uri` and clears `workspace_dir` (`MainActivity.kt:5647-5654,6162-6192`).
- SAF file APIs: list/read/write/mkdir/delete/rename/search with approval gates (`MainActivity.kt:5771-5863`); path traversal and root deletion blocked (`5724-5731,5830,5838`).
- Permission loss: `/workspace/state.permissionOk:false` and SAF calls return 400 "Workspace folder permission expired" (`5505-5512,5720`).
- SAF mirror for OpenCode: `syncIn()` hashes files, `syncOut()` writes changed manifest files and detects conflicts (`AndroidOpenCodeWorkspace.kt:121-181`).

## 3. Documented unresolved risk

`activeWorkspaceState()` calls `syncIn()` on every state query for mirrored workspaces and `syncIn()` deletes the mirror root first. A workspace refresh before `sync-out` can wipe mirror-only OpenCode edits; `syncOut()` also ignores newly created mirror files. Not changed because a safe fix requires a broader sync redesign. Marked **BLOCKED/NOT TESTED** for app-level verification.

## 4. Device tests

All SAF picker/CRUD/revocation/restart cases are **BLOCKED** without UI automation; exact steps in device record.
