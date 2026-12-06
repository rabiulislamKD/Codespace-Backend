# CodeSpace v29 — Terminal Send Button

## User-facing change
Added a visible, touch-friendly **Send** button to the terminal command input, matching the familiar mobile terminal workflow.

## Implementation
- Added an accessible `termSend` button beside `termCmd` in the canonical workspace HTML and Android WebView `index.html`.
- Added responsive styling with a 40 px minimum touch target on narrow/mobile layouts.
- Refactored command submission into one `submitTermCommand()` handler shared by Enter and the Send button.
- Prevents duplicate submissions while a command is pending and restores the button after completion.
- Keeps the command input and Send button visible when an interactive PTY/xterm is active, so users can send complete commands without losing direct interactive terminal input.
- For PTY sessions, does not locally echo the command into the plain-text output buffer; the PTY remains responsible for terminal echo.
- Rebuilt `app/src/main/assets/codespace-web/js/app.js` from the canonical `codespace-core-3.18.4/src-js` modules.

## Files changed
- `codespace-core-3.18.4/my-chat-agent-v3.html`
- `codespace-core-3.18.4/css/01-base.css`
- `codespace-core-3.18.4/src-js/17-terminal.js`
- `app/src/main/assets/codespace-web/index.html`
- `app/src/main/assets/codespace-web/css/01-base.css`
- `app/src/main/assets/codespace-web/js/app.js` (generated bundle)
- `verify-terminal-send-button.cjs` (new regression checks)

## Verification executed
- `node verify-terminal-send-button.cjs` — 7/7 passed.
- `node verify-android-terminal.cjs` — 19/19 passed.
- `node codespace-core-3.18.4/verify-bridge.cjs` — 89/89 passed.
- `node --check codespace-core-3.18.4/src-js/17-terminal.js` — passed.
- `node --check app/src/main/assets/codespace-web/js/app.js` — passed.
- `node --check verify-terminal-send-button.cjs` — passed.
- Android browser bundle rebuilt successfully from 32 canonical source modules.

## Limitations
No Gradle build, APK build, emulator run, or physical-device UI test was performed in this environment. The tests verify source wiring and regression invariants; the final touch interaction should still be checked on the target Android device.
