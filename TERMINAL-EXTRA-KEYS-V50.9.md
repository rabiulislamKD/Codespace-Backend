# CodeSpace Android v50.9 — Termux-style terminal extra keys

## UI
- Added a horizontally scrollable, text-only extra-key row below the terminal viewport.
- Keys: `ESC`, `CTRL`, `ALT`, `TAB`, `-`, `/`, `|`, `UP`, `DOWN`, `LEFT`, `RIGHT`, `HOME`, `END`.
- No icons, separate command editor, or Send button were added.
- The key row remains visible with either the xterm surface or the inline prompt fallback.

## Input behavior
- PTY sessions receive terminal control bytes and ANSI cursor sequences through the existing ordered PTY input queue.
- `CTRL` and `ALT` are one-shot modifiers; they reset after the next key.
- Physical keyboard keys work with the latched modifiers in xterm and raw-PTY capture modes.
- Pipe fallback maps basic Ctrl+A/E/C/U/K/W to prompt editing; it cannot deliver terminal signals because it has no PTY. Ctrl+C with an empty prompt explains that limitation.
- In pipe mode, TAB inserts two spaces and arrows navigate command history or move the caret.

## Verification
- `terminal-extra-keys.test.js`: 4 tests.
- `terminal-inline-screen.test.js`: 9 tests.
- Terminal performance, polling and parity suites run with this release.
- Android terminal, shell/dock, PTY, touch, Agent Bridge and Termux PTY build verifiers run separately.
- Android NDK compilation, APK build and physical-device keyboard behavior remain unverified in this environment.
