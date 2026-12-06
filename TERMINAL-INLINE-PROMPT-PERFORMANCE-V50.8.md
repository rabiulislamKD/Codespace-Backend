# CodeSpace Android v50.8 — inline terminal prompt and performance pass

## User-facing terminal change

- Removed the detached/hidden command-capture element from the default terminal layout.
- The command editor is now a borderless, transparent text input placed directly after the shell prompt on the terminal's prompt line. It has no separate frame, background, input row, or Send button.
- Tapping the command line opens the Android keyboard; pressing Enter dispatches directly to the active pipe-mode shell.
- PTY sessions with xterm enabled continue to use xterm's native terminal input, prompt, cursor, scrollback and control-key behavior.
- A raw-PTY degraded fallback retains an invisible keyboard capture only when xterm cannot load; the shell's PTY echo remains the displayed input, and no second visible prompt is added.
- Run Active File continues to populate the same inline command control and invoke Enter.

## Performance improvements

- Printable PTY input is coalesced for up to 12 ms before a bridge write; Enter and control sequences flush the pending buffer immediately, preserving input order.
- Local Android terminal polling now adapts between a fast 350 ms cadence during output, a bounded 500–1600 ms idle cadence, and a bounded 700–2400 ms error-retry cadence. Polling remains single-flight and pauses while hidden.
- Plain-text fallback output now appends to its existing text node and trims the oldest content at the existing 120,000-character bound, rather than replacing the complete transcript on every animation frame.
- Existing animation-frame output coalescing, scroll-follow behavior, xterm scrollback cap, and single-flight poll safeguards remain in place.

## Files changed

- `app/build.gradle` (version code 31868; version name 3.19.1-android-v50.8)
- `codespace-core-3.18.4/src-js/17-terminal.js`
- `codespace-core-3.18.4/my-chat-agent-v3.html`
- `codespace-core-3.18.4/css/01-base.css`
- generated `codespace-core-3.18.4/js/app.js`
- Android WebView mirrors: `index.html`, `css/01-base.css`, `js/17-terminal.js`, `js/app.js`
- terminal inline-screen, polling and performance regression tests
- terminal release verification scripts

## Verification

- Terminal inline-screen, input batching, bounded output, adaptive polling, and Phase 13 combined Node tests: **35/35 passed**.
- Terminal inline-screen verifier: **17/17 passed**.
- Android terminal: **19/19 passed**.
- Android shell and dock: **14/14 passed**.
- Android native PTY: **36/36 passed**.
- Android Bash runtime: **14/14 passed**.
- Termux native PTY builder: **31/31 passed**.
- Android Agent Bridge: **18/18 passed**.
- OpenCode Termux parity: **31/31 passed**.
- OpenCode primary route: **4/4 passed**.
- OpenCode session routing: **4/4 passed**.
- JavaScript syntax checks passed; canonical and Android terminal modules, bundles, and styles match.
- The full package `npm test` run started but hit the 120-second execution limit after test 437; it did not produce a full-suite summary, so no full-suite pass is claimed.
- ZIP integrity is checked after packaging.

No Android Gradle/Kotlin build, APK build, emulator run, or physical-device Android keyboard test was performed in this environment.
