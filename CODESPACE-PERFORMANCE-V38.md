# CodeSpace performance pass v38

## Scope

This pass continues v37's OpenCode CLI probe/polling optimizations. It targets idle Android resource use while CodeSpace is backgrounded; it does not change provider inference, OpenCode model selection, terminal process execution, or MCP tool behavior.

## Changes

### 1. Pause local Android terminal polling in the background

- Canonical terminal runtime (`codespace-core-3.18.4/src-js/17-terminal.js`) now stops its scheduled `/term/read` polling and terminal-list refresh timer when the WebView becomes hidden.
- The polling functions independently guard against hidden-document calls, so a queued timer or manual refresh cannot make background bridge requests.
- On return to the foreground, CodeSpace refreshes the terminal list and immediately resumes reading from the existing incremental `since` cursor. Native terminal processes continue running; output is not discarded by this UI pause.
- The Android standalone terminal module receives the equivalent pause/resume behavior. Its terminal list refresh interval is aligned to 8 seconds.

### 2. Suppress background task/sandbox watcher requests

- `taskWatchTick()` and `sandboxWatchTick()` now return before making bridge requests while `document.hidden` is true.
- Their existing foreground intervals and task/sandbox state handling remain unchanged. The next normal tick after foregrounding resumes updates.

### 3. Rebuilt browser bundle and tests

- Rebuilt `app/src/main/assets/codespace-web/js/app.js` from all 32 canonical JS modules.
- Added `terminal-background-polling.test.js` with coverage for pause/resume, cursor preservation, standalone parity, and hidden task/sandbox watcher behavior.
- Updated the existing terminal performance assertion for the new hidden-state guard.

## Expected effect (cadence-derived, not device benchmark)

With the canonical Android local terminal panel open, the former 500 ms read loop could issue up to 120 read requests/minute, plus one terminal-list refresh every 8 seconds (7.5/minute). While the app is hidden, this pass suppresses those requests. The actual reduction depends on whether the terminal panel is open and whether the app is backgrounded. The native shell process itself is not paused or killed.

## Verification performed

- Focused Node test batch: **54/54 passed**.
- OpenCode Termux parity: **31/31**.
- OpenCode MCP source integrity: **25/25**.
- OpenCode MCP JavaScript runtime: **6/6**.
- OpenCode auth state: **7/7**.
- OpenCode session routing: **4/4**.
- OpenCode model discovery: **8/8**.
- Android terminal: **19/19**.
- Android Git: **25/25**.
- Android SAF execution: **41/41**.
- Workspace search behavior: **10/10**.
- Workspace search bounds: **15/15**.
- Android background resource bounds: **8/8**.
- Total across the listed current verification batches: **253 checks/tests passed**.
- All 32 canonical JavaScript modules and the rebuilt Android browser bundle passed `node --check`.
- `unzip -t` passed for the final source package.

## Limitations

- No Android APK/Gradle build was run; this environment has no usable Gradle wrapper/system Gradle for this project.
- No physical-device CPU, RAM, battery, or thermal profiling was performed.
- These are source-level and automated regression checks, not a device benchmark. Foreground terminal polling responsiveness remains unchanged at its existing cadence.
