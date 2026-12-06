# CodeSpace performance audit – next pass

## Changes
- Updated the canonical Android browser integration in `codespace-core-3.18.4/src-js/15-editor.js`.
- Reduced the Android native-browser fallback bounds audit from every 450 ms to every 1000 ms.
- The fallback audit now skips work while `document.hidden` is true and immediately synchronizes on `visibilitychange` when the WebView returns to the foreground.
- Kept resize, scroll, visual viewport, ResizeObserver, MutationObserver, pointer and immediate startup synchronization paths.
- Rebuilt `app/src/main/assets/codespace-web/js/app.js` from the 32 canonical `src-js` modules using `build-android-web-bundle.cjs`.

## Verification
- JavaScript syntax checks: passed for the modified source module and rebuilt bundle.
- Android touch/browser interaction checks: 13/13 passed.
- Android agent bridge checks: 18/18 passed.
- Android local services checks: 24/24 passed.
- Android SAF workspace checks: 16/16 passed.
- Android Bash runtime checks: 14/14 passed.
- Full Node test suite: did not complete within 120 seconds; it reached test 405 before the command timeout. This is not a full-suite pass and requires follow-up isolation of the slow/hanging test group.

## Limitations
- No Android Gradle build or physical-device profiling was run in this environment.
- This pass intentionally did not delete application functions or features. Static search alone is not enough to prove that dynamically referenced bridge functions are dead code.
- Desktop browser polling was left unchanged because its regression checks explicitly require the existing 400 ms audit cadence.


## Follow-up pass (v5 → v6)
- `31-workspace-shell.js`: the one-second terminal activity-indicator poll now returns immediately while `document.hidden` is true. Native terminal processes are not paused or terminated; the UI badge resumes updating on the next visible tick.
- Rebuilt the Android app bundle from all 32 canonical JavaScript modules.
- Refreshed the phase-26 UI source/bundle hash fixture and added a regression assertion for the visibility guard.
- Targeted verification: Android parity preservation and phase-26 native permission suites passed (72 tests total after adding the new assertion).
- Remaining limitations: no Gradle wrapper/build or physical-device benchmark was available in this pass; the complete Node test suite was not run to completion.


## Follow-up pass (v6 → v7)
- `codespace-core-3.18.4/src-js/06-chat-render.js`: history reconstruction now builds the visible transcript in a detached `DocumentFragment` and appends it once, rather than attaching every historical message directly to the live WebView. This avoids repeated live-layout work during session switches and Load older messages.
- Historical user messages no longer trigger individual auto-follow animation-frame requests during reconstruction. Normal live-message auto-follow remains unchanged.
- User attachments and tool screenshots use lazy loading and asynchronous image decoding to avoid eagerly decoding off-screen images.
- Rebuilt desktop and Android bundles from their canonical JavaScript sources; refreshed the phase-26 source/bundle hash fixture.
- New regression coverage: three checks for fragment batching, auto-scroll suppression during history reconstruction, and deferred image loading.
- Verification: targeted chat/composer/workspace/Android stream tests passed 17/17; phase-26 native permission suite passed 67/67 after hash refresh; JavaScript syntax checks and both bundle rebuilds passed.
- Limitations: no Android Gradle build, WebView device profiling, or physical-device test was available. No measured FPS or memory reduction is claimed.

## Follow-up pass (v7 → v8)
- Unified model-provider and bridge event-stream parsing around `readSSEBody()` in `codespace-core-3.18.4/src-js/02-sse-streams.js`.
- Fixed EOF handling: the final `data:` payload is now dispatched even when the provider closes the stream without a trailing newline or blank separator. This prevents losing a final text delta, usage record, or tool-call fragment.
- Added support for LF, CRLF, and CR line endings, including CRLF split between network chunks; handles multi-line `data:` payloads and skips SSE comments and `[DONE]` markers.
- Preserved compatibility with gateways that emit independent JSON `data:` lines without the normal blank event separator; malformed lines do not poison the next valid event.
- `10-model-adapters.js` delegates to the shared parser while preserving in-stream retry tagging and AbortError semantics. `consumeSSE()` now uses the same parser for terminal and preview streams.
- Rebuilt the desktop and Android generated bundles from canonical sources and refreshed the Phase 26 UI/bundle hash fixture.
- Verification: provider/stream, Android native stream, Chat Z.ai message conversion, chat-history rendering and Phase 26 native-permission test groups passed 97/97; model/thinking verification passed 38/38; focused 3.12.8 verification passed 16/16; all 32 canonical JavaScript modules and both generated bundles passed `node --check`.
- One separate legacy static verifier (`verify-chat-zai.cjs`) still fails its old HTML assertion that expects `data-route="zai"` between the composer rows. The actual `chat-zai-messages` regression tests pass; this audit did not change the composer markup.
- Limitations: no Gradle build, Android device/WebView runtime test, real-provider streaming test, or memory/FPS benchmark was performed. The complete repository test suite was not run to completion in this pass.

## Follow-up pass (v8 → v9)
- `codespace-core-3.18.4/src-js/01-core-helpers-state.js`: IndexedDB session writes are now coalesced with a 180 ms debounce, avoiding one full-store read/write transaction for every rapid chat/tool/token persistence event.
- Writes are serialized. A mutation made while a transaction is in flight marks the store dirty and causes a second latest-state snapshot before the writer becomes idle; deletions still remove stale session keys.
- The compact `localStorage` recovery copy remains synchronous/immediate. Pending IndexedDB writes are flushed on `pagehide` and when the document becomes hidden, reducing the extra delay during app backgrounding or navigation.
- Rebuilt the desktop bundle with `tools/build-web.cjs` and the Android WebView bundle with `build-android-web-bundle.cjs` from canonical source modules.
- Added five focused tests covering burst coalescing, mid-write mutation, delete propagation, pagehide flushing and immediate localStorage fallback. Targeted combined regression tests passed 44/44.
- Android source verification passed: SAF execution 23/23, agent bridge 18/18, local services 24/24, Bash runtime 14/14, terminal 18/18, browser agent 12/12. Model/thinking verification passed 38/38; Chat Z.ai static verification 6/6; CodeSpace 3.18.4 fixes verification 9/9; Phase 26 UI/security suite 67/67.
- Two stale test assumptions were corrected without changing composer runtime code: the queued-message CSS assertion now accepts the current single-column four-row grid, and the Chat Z.ai verifier now checks its route entry inside the bottom-row engine menu.
- Full `npm test` did not complete within the 200-second command limit; the output reached test 420 before timeout. This is incomplete, not a full-suite pass.
- All canonical JavaScript source modules and both generated bundles pass `node --check`.
- Limitations: this environment has no Gradle executable/wrapper, so no Android Gradle build or APK was produced. No physical Android-device test or measured memory/FPS benchmark was performed.

## Follow-up verification (v9 package check)
- Focused regression group rerun: IndexedDB persistence, chat-history rendering, composer attachment/folder picker, and Chat Z.ai message conversion passed 17/17.
- Rebuilt the desktop bundle from canonical `src-js` with `tools/build-web.cjs` (911,275 bytes) and the Android WebView bundle from 32 canonical modules (968,912 bytes).
- `node --check` passed for all 32 canonical JavaScript modules and both rebuilt bundles.
- Android source verification rerun: SAF execution 23/23, agent bridge 18/18, local services 24/24, Bash runtime 14/14, terminal 18/18, browser agent 12/12.
- Full `npm test` was retried with a 240-second limit; 433 tests completed with no reported failures before the command time limit. The suite did not finish, so it remains incomplete and must not be described as a full-suite pass.
- No Android Gradle build, APK, physical-device test, real-provider integration test, or measured FPS/memory benchmark was produced.

## Follow-up pass (v9 → v10)
- Hardened IndexedDB session persistence recovery in `codespace-core-3.18.4/src-js/01-core-helpers-state.js`.
- A rejected IndexedDB open promise is now cleared so a transient open failure does not permanently poison later persistence attempts.
- Database handles close and reset on `versionchange`, allowing schema upgrades or storage resets to reopen cleanly.
- Failed write transactions keep the latest snapshot marked dirty and retry with bounded exponential backoff (1.5s to 30s). The synchronous compact localStorage recovery copy remains unchanged.
- Added a regression test simulating a failed transaction followed by a successful retry; persistence suite passes 6/6.
- Rebuilt desktop and Android bundles from canonical sources. All 32 canonical JavaScript modules and both generated bundles pass `node --check`.
- Focused chat/persistence tests pass 9/9. Android source checks pass: SAF 23/23, agent bridge 18/18, local services 24/24, runtime 22/22, browser agent 12/12.
- Full `node --test tests/*.test.js` was attempted with a 240-second limit; it reached test 394 with no reported failures before timing out. This remains incomplete, not a full-suite pass.
- No Android Gradle build, APK, physical-device test, or measured memory/FPS benchmark was produced.

## Follow-up pass (v10 → v11)
- `app/src/main/java/com/codespace/android/MainActivity.kt`: added one shared WebView disposal path for browser tabs and the main IDE WebView. It detaches each view from its parent, removes Activity-owned context-menu/selection callbacks and the privileged `CodeSpaceNative` JavaScript interface, clears the Activity-capturing WebChromeClient/WebViewClient, removes child views, then destroys the WebView.
- Browser tab close, per-tab close, and Activity destruction now use the shared disposal path instead of destroying WebViews while callbacks/listeners remain installed.
- Activity shutdown marks the Activity as destroyed, removes queued browser-agent Handler callbacks, completes any pending file chooser with `null`, and prevents an in-flight browser-agent wait callback from re-queuing its poll after shutdown.
- Chat-history storage/rendering was deliberately preserved: history reconstruction already displays older messages in 80-message increments and attached images use lazy loading/asynchronous decode. This pass does not delete or truncate saved transcripts or images.
- Added `tests/android-webview-lifecycle-cleanup.test.js` with four regression checks for listener/bridge detachment, tab cleanup, Activity shutdown cleanup, and post-destroy poll suppression.
- Focused Node test group (browser bridge, WebView lifecycle, chat history and IndexedDB persistence): 20/20 passed.
- Android source checks passed: SAF 23/23, agent bridge 18/18, local services 24/24, runtime 22/22, browser agent 12/12 (99 checks total).
- Rebuilt the desktop bundle (912,312 bytes) and Android WebView bundle (969,949 bytes). All 32 canonical JavaScript source modules and both generated bundles passed syntax parsing.
- Limitations: no Gradle executable/wrapper or Android SDK was available, so Kotlin/Android compilation and APK generation could not be run. No physical-device WebView lifecycle test, leak profiler, heap measurement, FPS benchmark, or full Node test-suite pass was produced. The lifecycle regression tests are source-level checks, not proof of runtime leak elimination.


## Version 12 — Firebase chat history backup and restore

- Added account-scoped Firebase Storage snapshots and a Firestore current-snapshot pointer for Android CodeSpace history.
- Added explicit Backup / Restore actions under File → Firebase Connect after Google sign-in. Restore is confirmed and merges by session ID and update time, never deleting local-only sessions.
- Added gzip size limits, SHA-256 verification, UID-scoped security-rule templates, malformed-record validation, and a guard against backing up a failed/partial IndexedDB hydration.
- Focused verification: Firebase history/auth, IndexedDB persistence, chat-history render, Android WebView cleanup and Phase 26 native-permission groups passed 106/106. Both bundles and 32 JS modules passed syntax checks.
- Not verified: live Firebase account/connectivity, remote Storage/Firestore rules deployment, Android Gradle/APK build, or physical-device restore. Desktop source remains absent, so restore support is Android-only in this archive.

## Terminal and tool responsiveness optimization (December 2026)

### Changes
- Terminal output from SSE and native polling is coalesced and rendered once per animation frame instead of forcing a terminal/DOM update for every incoming chunk.
- The pending display queue is bounded at 1 MiB and exposes a visible truncation marker if the renderer falls behind; the terminal's persistent server/native output buffers remain unchanged.
- Android Local terminal polling is single-flight, uses a recursive 500 ms poll (rather than a 700 ms interval that could overlap slow requests), and is disabled for remote bridges that already use SSE.
- Terminal session-list polling is reduced from 4 seconds to 8 seconds.
- Workflow diagnostics are decoupled from terminal-list refresh and run every 15 seconds only while the document is visible and the bridge is connected (previously 5 seconds, plus an additional call from each terminal-list refresh).
- Terminal fit/resize work is coalesced to one animation frame.
- SAF terminal sync-out is now dirty-gated, protected against concurrent sync attempts, and throttled to one retry per 30 seconds after failure. Merely opening an interactive shell no longer marks the workspace dirty; submitting terminal input or running a one-shot shell command does.

### Verification
- Added `tests/terminal-tool-performance.test.js` for output batching, single-flight local polling, refresh decoupling, and SAF sync gating.
- Existing Phase 13 terminal parity tests and Android terminal source checks are run for this change.
- Source checks do not replace Android Gradle compilation or physical-device throughput/memory measurements.

### Actual command results for this pass
- `node --test tests/terminal-tool-performance.test.js tests/antigem-phase13-terminal-parity.test.js` — **16/16 passed**.
- `node verify-android-terminal.cjs` — **19/19 passed**.
- `node verify-android-saf-execution.cjs` — **23/23 passed**.
- `node verify-android-local-services.cjs` — **24/24 passed**.
- `node verify-android-bash-runtime.cjs` — **14/14 passed**.
- `node verify-android-node-runtime.cjs` — **50/50 passed**.
- `node verify-android-runtimes.cjs` — **22/22 passed**.
- `node --check` on all 32 canonical JS modules, desktop `js/app.js`, and Android `app.js` — passed.
- Desktop bundle rebuilt with `node tools/build-web.cjs`; Android bundle rebuilt with `node build-android-web-bundle.cjs`.
- Full `npm test`, Android Gradle/APK build, and physical-device profiling were not run in this pass.

## Follow-up pass (v15 → v16): responsive code indexing
- `codespace-core-3.18.4/agent-server.js`: changed the code-index builder to an async operation. File metadata and source contents are read with `fs.promises`, and the builder yields to the event loop after each batch of 16 candidates so long indexing runs do not monopolize the bridge's JavaScript thread.
- Converted code-index consumers and HTTP routes to await the asynchronous index, including search, symbols, references, related files, project map, unused-symbol analysis, rename impact analysis, direct rebuild, and background index tasks.
- Concurrent first searches now wait for an already-running initial index build rather than failing immediately with an "already building" error.
- Preserved the existing index file/byte/line limits, secret filtering, ignore rules, ranking, stale-index semantics, and explicit rebuild behavior. This is a responsiveness change, not a claim that total indexing time is lower.
- Added `tests/code-index-responsive.test.js` for yielding, async file reads, awaited routes, and concurrent first-search handling.
- Verification pending in this worktree; no Android device or real large-workspace benchmark is available here.
- Verification completed: `node --check agent-server.js` passed; focused Node regression group passed **33/33** (code-index responsiveness, server guards, task-center lifecycle, and terminal performance tests).
- `node verify-server-hardening.cjs` passed **31/31**; `node verify-task-center.cjs` passed **15/15**; `node verify-self-repair.cjs` passed **11/11**.
- `node verify-bridge.cjs` did not pass: its static assertion at `verify-bridge.cjs:157` expects a particular `setAgentChromeMode()` call layout. This change did not modify browser-bridge source; the failure is recorded rather than treated as a pass.
- No full `npm test`, Android Gradle/APK build, physical-device test, or real large-workspace responsiveness benchmark was completed in this pass.


## Phase 27 — Browser bridge queue bound (2026-12-03)

- Added a hard cap of 64 outstanding browser bridge commands, checked before promise/timer allocation.
- Keeps the existing per-command timeout and timeout cleanup of both pending and queued entries.
- Added `tests/browser-bridge-queue-guard.test.js`.
- Focused tests: 27/27 passed; server hardening 31/31; task center 15/15.
- `verify-bridge.cjs` still has one source-layout assertion failure at `setAgentChromeMode();` (line 157); endpoint/action checks before it pass.
- No live extension stress test, device test, or runtime benchmark performed.


## Follow-up pass (v17 → v18): AI retry and Android stream efficiency
- `codespace-core-3.18.4/src-js/10-model-adapters.js`: fixed `sleepAbortable()` so it rejects immediately for an already-aborted signal and removes its abort listener on both normal timeout and cancellation. Previously each successful retry delay left a listener attached to the turn's signal until that signal eventually aborted, allowing listeners to accumulate over repeated retries.
- `app/src/main/java/com/codespace/android/MainActivity.kt`: increased native provider response read buffer from 8 KiB to 32 KiB. This can reduce Base64 conversion and WebView event dispatch overhead on high-throughput streams while retaining incremental delivery and without waiting for an artificial batch timer. It does not establish a measured speedup.
- Added regression tests for retry-sleep listener cleanup (normal completion, already-aborted signal, and cancellation) and for the Android stream buffer size. Updated the no-unsolicited-auto-repair test to assert the actual 15-second, visible-page-only workflow refresh interval instead of its stale 5-second expectation.
- Desktop and Android WebView bundles rebuilt from canonical sources.
- Focused tests: `node --test tests/model-adapters.test.js tests/android-native-stream.test.js tests/android-native-bridge.test.js tests/copilot-fallback.test.js tests/chat-zai-messages.test.js` — **37/37 passed**. The stale auto-repair regression test also passes after updating its expected interval.
- `node verify-server-hardening.cjs` — **31/31 passed**; `node verify-providers.cjs` — **25/25 passed**; `node verify-copilot-fallback.cjs` — passed; `node verify-chat-zai.cjs` — **6/6 passed**.
- `node verify-bridge.cjs` still fails its existing static source-layout assertion at `setAgentChromeMode();` (line 157); the failure is unrelated to this pass and is not marked as passed.
- Full `node --test tests/*.test.js` was attempted with a 240-second limit; it reached test 427 before the command timed out, so a complete suite result is unavailable. The run included a stale 5-second interval assertion which was fixed afterward; the full suite was not rerun.
- No Android Gradle/Kotlin build, APK, physical-device stream test, or measured latency/memory benchmark was run.
