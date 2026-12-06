# CodeSpace v25 — Workspace Tree and Index Consistency Review

## Review of v24
The v24 change-version approach is logically sound: invalidations advance a generation counter and an index build compares the starting value with the value at publication. That prevents a build from being marked fresh after a recorded mutation. The original v24 regression test was only a source-pattern check, however, so it did not prove the behavior under asynchronous ordering. v25 extracted the publication decision into `codespace-core-3.18.4/code-index-state.cjs` and added behavior tests for unchanged roots, mutations during a build, workspace switches, and workspace closure. It also tests the actual `invalidateCodeIndex()` function before the first index has been built.

## Additional bug found
The Explorer's `loadDir()` accepted every response in completion order. An earlier request could therefore overwrite a newer listing, and a response from a previously selected workspace could repopulate the cache after the cache had been cleared for the new workspace.

## Changes
- Added workspace-generation tracking and per-directory request IDs to the Explorer cache.
- Older responses and failures are ignored if a newer request for the same folder has started.
- Workspace resets invalidate outstanding requests; stale refreshes no longer redraw over the new workspace.
- Git branch changes, Git-added/deleted paths, and successful pulls invalidate the open directory snapshots and reload the Explorer. Status-only marker changes redraw without forcing a filesystem rescan.
- Applied reset guards during browser folder selection, native/bridge workspace changes, and bridge reconnection.
- Mirrored the changes in the Android-embedded `app/src/main/assets/codespace-web/js/app.js` and desktop/core `src-js` sources; rebuilt `codespace-core-3.18.4/js/app.js`.
- Bumped both service-worker cache versions so devices do not keep serving the old cached app bundle.

## Verification
- `node --test tests/code-index-responsive.test.js tests/code-index-state.test.js tests/workspace-explorer-cache.test.js` — 16/16 passed. The Explorer tests deliberately resolve old requests after newer requests and after a workspace reset.
- `node tools/build-web.cjs` — rebuilt `js/app.js` successfully.
- `node --test tests/git-explorer-refresh.test.js` — 4/4 passed, including branch changes, added/deleted paths, pull refresh, and modifier-key behavior.
- Combined targeted regression run across index, Explorer, Git refresh, Android parity, native bridge, terminal performance, server guards, task center, and workspace initialization — 69/69 passed.
- `node --check` passed for `agent-server.js`, `code-index-state.cjs`, all changed frontend fragments, the rebuilt core bundle, and the Android-embedded bundle.
- Full `npm test` was attempted twice (120-second and 300-second limits). Both runs stopped making progress after reporting test 433 as passed; the full suite did not complete, so no full-suite pass is claimed. The targeted test files completed in separate runs (69/69 passed); their result is not a full-suite pass.

## Main files changed
- `codespace-core-3.18.4/agent-server.js` and new `codespace-core-3.18.4/code-index-state.cjs`
- `codespace-core-3.18.4/src-js/15-editor.js`, `16-explorer.js`, `18-sidebar-connections.js`, and `20-git-permissions.js`
- `codespace-core-3.18.4/js/app.js` and Android embedded `app/src/main/assets/codespace-web/js/app.js`
- Both PWA service workers and new regression tests in `codespace-core-3.18.4/tests/`

## Limitations
The tests exercise the actual frontend functions in a VM with controlled asynchronous filesystem-list responses and test the real freshness helper/invalidation function. They do not exercise a live Android SAF provider, a real WebView/service-worker update, or concurrent edits against a running production bridge. No Gradle build, APK build, or physical-device test was run.
