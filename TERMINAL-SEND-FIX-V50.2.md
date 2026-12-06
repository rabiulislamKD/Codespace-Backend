# CodeSpace Android v50.2 — Terminal Send feedback fix

## Change
- Terminal command submission now reports clearly when Agent Bridge is disconnected instead of silently leaving the command in the input.
- If a new terminal session cannot be started (including a terminal-start approval that was not granted), CodeSpace preserves the typed command and shows an actionable error.
- Existing Send-button and Enter-key handlers continue to use the same submission function.
- Termux/OpenCode routing, shell selection, and native command execution behavior were not changed.

## Verification
- Terminal Send source checks: 9/9 passed.
- Android terminal source checks: 19/19 passed.
- Terminal performance tests: 4/4 passed.
- Android browser bridge tests: 6/6 passed.
- Android native bridge tests: 7/7 passed.
- JavaScript syntax checks passed for the edited source and both generated bundles.
- Two existing test files still contain stale assertions unrelated to this change: `antigem-phase13-terminal-parity.test.js` and `terminal-background-polling.test.js`.

No Kotlin compilation, APK build, or on-device test was performed in this environment.
