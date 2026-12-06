# CodeSpace v27 — SAF Cursor Enumeration

## Review finding
The v26 transfer-safety limits were applied after `DocumentFile.listFiles()` had already materialized an entire directory. A provider exposing an unusually large directory could therefore allocate a large array before the 100,000-entry guard ran. This meant the documented cursor-enumeration follow-up remained unresolved in the execution mirror import path.

## Fix
- `AndroidSafExecutionWorkspace.syncIn()` now traverses provider directories through `SafWorkspaceSearchNode.visitChildren()`, which queries `DocumentsContract` and iterates a cursor one row at a time.
- The depth and total-entry guards run during cursor iteration, so enumeration stops as soon as a configured limit is crossed.
- The import map stores lightweight cursor-backed nodes rather than `DocumentFile` objects produced by eager directory listings.
- File content is still read through bounded streams, with actual per-file and aggregate byte limits retained.
- The existing SHA-256 baseline, conflict handling, atomic local writes, and no-automatic-delete policy remain unchanged.

## Verification scope
Source-level regression checks confirm the SAF sync-in traversal uses the cursor-backed node and no longer calls `DocumentFile.listFiles()` for provider directory enumeration. The Node verifier does not execute Android `ContentResolver` or a real SAF provider. Android/Kotlin compilation and device testing must still be performed in an Android build environment.
