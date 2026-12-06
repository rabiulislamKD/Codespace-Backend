# CodeSpace Performance Audit — v19

## Scope
Continued from the v18 source package. This update fixes the browser bridge verifier and bounds Android native bridge work queues to prevent unbounded request accumulation during slow or blocked tool operations.

## Changes

### 1. Browser bridge verifier repaired
File: `codespace-core-3.18.4/verify-bridge.cjs`

- The renderer-dispatch test previously searched for the broad `if (call.name.startsWith('browser_'))` text. The first occurrence was a UI event handler, not the browser tool dispatcher. The test now anchors to the actual dispatcher condition, including the `deviceBrowser` branch.
- Updated the two `browser_run_js` result assertions to accept JSON-serialized string results (`"42"`, `"1"`), matching the existing renderer behavior.
- No production browser routing behavior was changed for this verifier repair.

### 2. Bounded Android native bridge executor
File: `app/src/main/java/com/codespace/android/MainActivity.kt`

- Replaced `Executors.newFixedThreadPool(8)` (unbounded work queue) with a `ThreadPoolExecutor` using 4 core / 8 maximum workers and a 64-request `ArrayBlockingQueue`.
- On saturation, the bridge now returns HTTP-style status `429` with a retry message through the existing async callback, rather than retaining unlimited queued WebView requests.
- Kept asynchronous execution and UI-thread callback delivery; no caller-runs fallback was introduced, so the WebView JavaScript interface thread is not forced to execute a long-running tool.
- Existing `shutdownNow()` lifecycle remains compatible with `ThreadPoolExecutor`.

### 3. Regression checks
File: `verify-android-local-services.cjs`

- Added checks for the bounded queue / worker ceiling and explicit overload response.

## Verification observed

- `node codespace-core-3.18.4/verify-bridge.cjs` — **89/89 passed**.
- Focused Node test batch (`model-adapters`, `browser-bridge-queue-guard`, `terminal-tool-performance`, `code-index-responsive`, `task-center`, `server-guards`) — **58/58 passed**.
- Android local services — **26/26 passed**.
- Android terminal — **19/19 passed**.
- Android SAF execution — **23/23 passed**.
- Android local API — **27/27 passed**.
- Android agent bridge — **18/18 passed**.
- Android runtime checks — **22/22 passed**.
- Android Bash runtime — **14/14 passed**.
- Android Node runtime — **50/50 passed**.
- Server hardening — **31/31 passed**.
- Task center verifier — **15/15 passed**.
- Desktop web bundle rebuilt successfully (`js/app.js`, 916,683 bytes).
- Android web bundle rebuilt successfully (32 modules, 974,320 bytes).

## Limitations

- No Android Gradle/APK build: this source tree has no Gradle wrapper and no system `gradle` executable in the build environment.
- No physical-device test or runtime saturation benchmark was performed. The queue cap and 429 behavior are source-verified; actual device responsiveness under load remains to be measured.
- Full `npm test` was not run in this pass; the focused 58-test batch above passed.
