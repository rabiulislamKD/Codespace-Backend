# CodeSpace Android performance optimization — v51.0

Baseline: CodeSpace Android source v50.9.

## Audit findings and changes

1. **Git status polling:** The previous 8-second poll ran whenever a workspace and bridge were active, even while Source Control was closed. It now polls every 30 seconds while the panel is closed and every 12 seconds while the panel is open. Polling is cancelled while the document is backgrounded and restarted on resume. Opening Source Control immediately refreshes status and selects the active cadence.
2. **Workflow status polling and rendering:** The previous fixed 15-second poll is now adaptive: 30 seconds when no terminal process is running and 20 seconds when one is running. It pauses while the document is hidden, refreshes promptly when a new interactive terminal starts, and resumes after foregrounding. Identical workflow snapshots no longer trigger replacement of the status chips and their DOM nodes.
3. **Android browser geometry:** When the integrated Browser panel is inactive, the one-second safety audit now exits before reading layout geometry or walking computed styles. It sends a single hide update only when the native browser was previously visible/valid; later inactive ticks do not repeat that IPC.
4. **Native browser tab lifecycle:** Selecting a tab resumes its WebView and pauses the other hidden tabs. Activity pause/resume also pauses and resumes the WebViews. The implementation deliberately does not call the process-wide `WebView.pauseTimers()` API, which could suspend unrelated WebViews.
5. **Perceived startup:** The in-page splash's automatic dismissal moved from 3.6 seconds to 1.2 seconds. This shortens the overlay dwell; it is not a measured reduction in actual application initialization time.
6. **Test harness cleanup:** The composer VM test harness now `unref()`s long (2-second or longer) simulated UI timers in Node. This prevents recurring UI refresh/retry timers from keeping the test process alive after a simulated interaction. It does not change Android/browser timer behavior.

Terminal command delivery, PTY input/output, OpenCode routing, provider selection, and the Termux extra-key row were not intentionally changed in this pass.

## Verification performed

- **70/70 focused Node tests passed** across 11 regression/performance test files, including the new seven-case runtime performance suite.
- **131/131 Android source verifier assertions passed** across six verifiers: terminal (19), shells (14), PTY (36), touch interactions (13), agent bridge (18), and Termux PTY build (31).
- JavaScript syntax checks passed for the changed source modules and both generated bundles.
- Desktop and Android generated bundles are byte-identical at **1,027,507 bytes** each.
- ZIP integrity was checked after packaging.

## Limits and items not verified

- The full `npm test` suite did not complete within the 240-second execution cap. Its partial output reached test 501 and included failures in older phase-contract tests whose expectations reference an earlier v47.7 version, an earlier auth source declaration, earlier runtime-route patterns, and a Phase 26 hash fixture that predates the current source. Two stale assertions about the old 15-second workflow timer were updated and the focused suite was rerun successfully; the complete suite was not rerun to completion.
- The Android APK was **not built**, and no physical-device or soft-keyboard test was performed. This workspace has no usable Android Gradle build toolchain.
- `node_modules` is absent, so the bundle builder reports that xterm.js assets were not bundled. Android continues to use its inline terminal fallback in this source archive. Install the project's npm dependencies and rebuild to include the full xterm renderer.
- No on-device FPS, RAM, battery, or startup benchmark was available. The polling and lifecycle changes are source-verified; actual device impact still requires an Android build and device run.
