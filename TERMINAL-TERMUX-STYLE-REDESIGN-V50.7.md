# CodeSpace Android v50.7 — Termux-style direct terminal input

## User-facing change

The terminal no longer has a separate command-entry row or Send button. Users tap the terminal surface, type at the shell prompt, and press Enter, matching the direct-input workflow used by Termux.

## Implementation

- Replaced the visible `termIn` composer and `termSend` button with one terminal screen containing output, an inline prompt for pipe-mode sessions, and a visually hidden keyboard-capture input.
- Tapping the terminal surface focuses the keyboard-capture input. The typed characters are displayed beside the prompt for pipe-mode sessions; PTY sessions display the shell's own prompt and echo.
- PTY input is serialized so fast successive characters, paste data, control keys and Enter preserve order.
- Enter sends `\r` to a PTY. For pipe-mode sessions it sends the command plus the shell-appropriate line ending through the existing approved `/term/write` route.
- Maps Backspace, arrow keys, Home/End, Insert/Delete, PageUp/PageDown, Tab, Escape and common Ctrl shortcuts to terminal control bytes when the PTY inline fallback is active.
- Uses difference-based PTY input synchronization so Android IME composition and its final input event cannot duplicate composed text.
- Preserves Run Active File by routing programmatic PTY commands through the same ordered input queue.
- Keeps the existing native PTY, shell-selection, Termux/OpenCode and approval bridges unchanged.
- Rebuilt the desktop and Android browser bundles from the canonical source modules. Gradle's existing `prepareTerminalAssets` task fetches the pinned xterm and fit-addon archives, verifies their SHA-512 integrity, and bundles them as offline Android WebView assets during APK packaging.

## Files changed

- `codespace-core-3.18.4/src-js/17-terminal.js`
- `codespace-core-3.18.4/my-chat-agent-v3.html`
- `codespace-core-3.18.4/css/01-base.css`
- `codespace-core-3.18.4/js/app.js` (generated)
- `app/src/main/assets/codespace-web/index.html`
- `app/src/main/assets/codespace-web/css/01-base.css`
- `app/src/main/assets/codespace-web/js/17-terminal.js`
- `app/src/main/assets/codespace-web/js/app.js` (generated)
- terminal regression tests and terminal verification scripts

## Verification performed

- Terminal inline-screen source checks: 16/16.
- Android terminal source checks: 19/19.
- Android shell and dock checks: 14/14.
- Android native PTY checks: 36/36.
- Termux native PTY build checks: 31/31.
- Bash runtime checks: 14/14.
- Android Agent Bridge checks: 18/18.
- OpenCode Termux parity checks: 31/31.
- OpenCode primary-route checks: 4/4.
- OpenCode session-routing checks: 4/4.
- Android touch interaction checks: 13/13.
- Targeted terminal, polling, performance, Phase 12 and Phase 13 Node tests: 41/41.
- JavaScript syntax checks passed; canonical and Android terminal modules, bundles and styles match; ZIP integrity verified after packaging.

## Limitations

No Android Gradle/Kotlin build, APK build, emulator run, or physical-device soft-keyboard test was performed in this environment. The source-level tests verify the submission path and event mapping; the final Android check must confirm that the WebView opens the device keyboard when the terminal screen is tapped and that Enter executes a command on the installed APK.

The inline plain-text fallback is intended for basic shell command input when xterm assets are unavailable; full terminal control-sequence rendering is provided by the pinned xterm assets prepared by Gradle for the Android APK.
