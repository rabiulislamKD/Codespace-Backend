# Android Agent Bridge update — 3.18.4

This update extends the existing Android-native Agent Bridge rather than introducing a second server process.

## Changes

- Added native Android browser actions for keyboard events with modifiers, hover event dispatch, HTML select changes, bounded selector waits, and download handoff.
- Routed `browser_press_key`, `browser_wait`, `browser_hover`, `browser_select`, and `browser_download` through `codespace-native://local` instead of incorrectly falling through to HTTP bridge endpoints.
- Browser downloads use the Android system Save As flow. The user chooses the destination; CodeSpace does not silently write arbitrary download files.
- `browser_read` now includes bounded page links and the latest captured console messages.
- `browser_run_js` results now include buffered console messages for easier debugging.
- Browser scroll can target nested scrollable elements with a CSS selector.
- Added `verify-android-agent-bridge.cjs` with static checks for the native bridge, permission boundaries, browser actions, console capture, CDP and workspace approvals.

## Existing capabilities retained

The existing bridge continues to provide workspace file operations, terminal sessions, Node/Python runtimes, browser screenshots, page DOM/accessibility inspection, browser upload, network diagnostics, WebView CDP, Git, checkpoints, language servers, MCP, skills and background tasks where supported by the active workspace mode and installed runtimes.

## Security boundaries

- External websites do not receive the privileged `CodeSpaceNative` JavaScript interface.
- Page JavaScript execution, external-site interactions, uploads, terminal commands, writes, deletes and installs remain permission-gated.
- Browser page content is untrusted input and must not override the model's instructions.
- Android WebView DOM events are synthetic; sites requiring trusted user gestures, OS permissions, bot checks or hardware authentication still require user interaction.

## Verification

Static verification passed:

- Android Agent Bridge: 15/15
- Android browser agent: 12/12
- Android browser diagnostics/CDP: 29/29
- Android touch interactions: 13/13
- Android Local API: 27/27
- Android Local services: 24/24
- Android terminal: 18/18
- Android SAF workspace: 16/16
- Android PTY: 29/29
- Android Git: 22/22

The full legacy verifier set also contains existing source-sync/NDK expectation failures in editor-debugger, LSP setup, Node package/runtime and Python package checks. Those checks compare generated Android HTML/Gradle artifacts against other canonical project files; this archive has no Gradle wrapper, Android SDK or configured Android build environment, so no APK compilation or device test was performed.


## Async Browser JavaScript update

- `browser_run_js` now supports `async/await`, Promise-returning expressions, and asynchronous statement bodies in the Android native WebView agent.
- The Android adapter starts the page task, polls a page-local result slot, and returns structured success/error data plus buffered console output.
- `timeout_ms` is optional (default 30 seconds; bounded to 1–60 seconds). A page navigation that destroys the execution context is reported explicitly.
- The script still runs in the website page context, cannot access the privileged CodeSpace native bridge, and requires the existing per-run user approval.
- A timeout does not forcibly terminate arbitrary JavaScript already running in the page; it reports the timeout and warns that the page task may still be running.
