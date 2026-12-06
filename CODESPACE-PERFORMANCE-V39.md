# CodeSpace performance and terminal lifecycle review — v39

## Review conclusion

The v38 background-polling strategy is sound for the Android WebView: the terminal UI can stop reading while hidden without pausing or stopping the native terminal process. Android's `terminalSnapshot()` is an offset-based, non-consuming read; it returns data from the requested offset plus the next absolute offset. A read that is canceled before its response is accepted can therefore be retried from the last acknowledged offset without discarding output.

The review identified two edge cases that v38 did not fully cover:

1. A terminal read already in flight during backgrounding could keep the poll lock held until the native callback timeout, delaying foreground updates.
2. A terminal opened programmatically after the page was already hidden could start its timers after the visibility event had occurred.

Both are corrected in v39.

## v39 changes

### 1. Abort in-flight terminal reads during backgrounding

- Each read receives its own `AbortController` and passes its signal through `bcall()` to the Android native bridge.
- Hiding or detaching the terminal aborts the pending JavaScript request, invalidates its generation, and releases the poll lock immediately.
- A late response from an older generation is ignored and cannot change the cursor or clear a newer poll's lock.
- The saved `since` cursor is only advanced after a current-generation response is accepted.

### 2. Prevent overlapping standalone reads

- The standalone Android terminal module now has the same single-flight guard, generation check, and abort handling as the canonical module.
- Its existing 700 ms foreground polling cadence and 8-second terminal-list refresh cadence are preserved.

### 3. Start polling only while visible

- `showTerminal()` no longer starts timers or issues refresh calls if the WebView is already hidden.
- On the next `visibilitychange` to visible, the standard resume path starts timers, refreshes the list, and immediately schedules a read.
- The native shell process is not stopped when the UI polling pauses.

### 4. Regression coverage and bundle rebuilds

- Replaced source-pattern-only checks with VM runtime tests for cancellation, cursor preservation, resume behavior, stale-response isolation, and single-flight polling.
- Added a source contract check for Android's offset-based, non-consuming terminal snapshot implementation.
- Rebuilt both `codespace-core-3.18.4/js/app.js` and the Android `app.js` bundle from canonical source modules.

## Verification performed

- Focused Node test batch: **51/51 passed**.
- Android terminal source verification: **19/19 passed**.
- Android background resource bounds: **8/8 passed**.
- OpenCode Termux parity: **31/31 passed**.
- OpenCode session routing: **4/4 passed**.
- OpenCode model discovery: **8/8 passed**.
- OpenCode auth state: **7/7 passed**.
- OpenCode MCP source integrity: **25/25 passed**.
- OpenCode MCP JavaScript runtime: **6/6 passed**.
- Terminal send-button verification: **7/7 passed**.
- OpenCode Termux primary-route regression: **4/4 passed**.
- All canonical JS source modules, both generated app bundles, and the Android standalone terminal module passed `node --check`.
- Both canonical and Android bundles were rebuilt after the final source edits.
- Final ZIP archive integrity check passed.

### Existing full-suite limitation

A full `npm test` run was attempted, but the suite exceeded the 300-second command limit before completing. During the run, five cases in the existing `opencode-cli-no-dir-flag-v43.test.js` failed with `ReferenceError: mcpConfig is not defined`. The exact same five failures were reproduced against the preceding v37 package, so they predate this terminal lifecycle change. They are not represented as passing in the focused v39 results.

## Limits

- No Android Gradle/APK build was run because the project environment has no usable Gradle wrapper or system Gradle.
- No physical-device validation was possible here. Device-specific behavior such as actual Android WebView visibility events, battery use, and foreground resume timing still needs testing on the user's phone.
- No measured CPU, memory, battery, thermal, or latency benchmark is claimed.
- This optimizes CodeSpace-side polling and bridge overhead; it does not make OpenCode provider inference faster or change provider quota limits.
