# CodeSpace v24 — Code Index Consistency Review

## Finding
The code index could incorrectly report a fresh snapshot when the workspace changed during an active index build. `invalidateCodeIndex()` previously only marked the index stale when an older completed index already existed. During the first build, or while a rebuild was running, a mutation could therefore be overwritten by the build's final `stale = false` assignment.

## Change
Updated `codespace-core-3.18.4/agent-server.js`:
- Added a monotonically increasing `changeVersion` to the in-memory index state.
- Every invalidation now increments that version, including before the first successful index build.
- Each build captures the version at its start.
- On publication, the index remains stale if the version changed during scanning.
- The build also checks whether the active workspace root changed or closed during scanning.
- A stale snapshot is retained as searchable data, but its status correctly communicates that it needs a rebuild.

Updated `codespace-core-3.18.4/tests/code-index-responsive.test.js`:
- Added a regression source test for mutation-version tracking and root-change detection.

## Verification
Passed:
- `node --test codespace-core-3.18.4/tests/workspace-initialization.test.js codespace-core-3.18.4/tests/code-index-responsive.test.js` — 6 tests passed (including the workspace initialization suite's 16 checks).
- `node --check codespace-core-3.18.4/agent-server.js`
- `node codespace-core-3.18.4/verify-bridge.cjs` — 89/89
- `node verify-android-workspace-search-behavior.cjs` — 10/10
- `node verify-android-workspace-search-bounds.cjs` — 15/15
- `node verify-android-git.cjs` — 25/25
- `node verify-android-saf-execution.cjs` — 23/23
- `node verify-android-terminal.cjs` — 19/19

## Scope and limitations
This is a consistency fix, not a measured indexing speed improvement. The regression test validates the source-level guard conditions; it does not simulate concurrent filesystem mutations against a live running CodeSpace server. No Android Gradle build, APK build, or device test was run.
