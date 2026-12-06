# CodeSpace performance / regression audit – v5

## Source cleanup
- Removed 1,962 bytes of obsolete v47.8/v47.9 composer CSS. Those rules positioned `.sendSlot` as a direct child of `.cbox`, but the current markup places it inside `.crow-bot`; the current v48.0 compact two-row toolbar rules remain authoritative.
- Kept the four-row `.cbox` grid and full-width textarea rules. No application JS or Kotlin behavior was removed in this pass.

## Regression maintenance
- Updated the terminal parity test to accept the current path-validation message (`Path escapes active workspace`) and current SAF cwd restriction wording.
- Updated the composer regression test to assert the actual `onclick` / `onchange` handlers used by the app.
- Refreshed the phase26 UI hash fixture for the three intentionally changed files: composer CSS, index HTML, and canonical editor source.

## Verification
- Targeted regression run: 84/84 passed across terminal parity, native permission, and composer / attachment / folder-picker tests.
- JavaScript syntax: passed for all checked canonical `src-js` and shipped Android JS bundle files (see command output from this audit session).
- Two previously suspected long-running tests (`opencode-cli-no-dir-flag-v43` and `opencode-exec-lifecycle-v44`) each passed when given a 30-second per-file timeout (9/9 and 18/18 respectively). The earlier 8-second isolation timeout was too short.
- Full suite: NOT completed. A 180-second run was stopped by the execution limit after approximately 421 tests had reported; this is not evidence of a test deadlock or a full-suite pass. Continue with slower test groups / a longer CI runner.
- No Android Gradle build, physical-device run, memory profile, or performance benchmark was available. Runtime performance improvement is therefore not claimed.
