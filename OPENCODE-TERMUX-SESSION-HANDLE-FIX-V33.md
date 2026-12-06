# OpenCode Termux session-handle fix — v33

## Confirmed baseline
The user verified both commands return `OK` with `reason: "stop"` in Termux:
- `opencode run --format json --model opencode/hy4-flash-free -- "Reply with exactly OK"`
- `opencode run --format json --model opencode/big-pickle -- "Reply with exactly OK"`

The same two commands also succeeded from `/storage/emulated/0/Website`, which rules out the selected project working directory as the trigger.

## Root cause found in the v32 Android web asset
The native runtime returns two different identifiers:
- `runId`: CodeSpace's run-manager key, used by `/opencode/run/read`, `/probe`, and `/cancel`.
- `sessionId`: OpenCode's `ses_*` conversation identifier, initially empty for a new session and later emitted by JSONL events.

The canonical `codespace-core-3.18.4/src-js/19-activitybar-composer.js` already had the correct separation, but the Android asset copy `app/src/main/assets/codespace-web/js/19-activitybar-composer.js` was stale and still used the OpenCode session ID for some native polling calls. The Android app loads its own assets/bundle, so fixing only the canonical source module is insufficient.

## v33 changes
- Synced the Android asset module to the canonical composer source.
- Rebuilt `app/src/main/assets/codespace-web/js/app.js` from all 32 canonical source modules.
- Kept `runHandle` stable for every native read, probe, and cancel request.
- Kept OpenCode `ses_*` identifiers separate, stored them for chat continuation, and returned both identifiers in their correct roles.
- Strengthened `verify-opencode-session-routing.cjs` to verify the canonical source, Android asset, and built Android bundle.

## Verification
- OpenCode session routing runtime checks: 4/4.
- Termux parity checks: 29/29.
- Model discovery checks: 8/8.
- Auth-state checks: 7/7.
- Android terminal checks: 19/19.
- Browser bridge checks: 89/89.
- SAF execution checks: 41/41.
- JavaScript syntax checks and ZIP integrity: passed.

These are source-level and host-side tests. No Android Gradle build, APK install, or live on-device CodeSpace run was performed. The Termux successes are user-provided device evidence; v33's actual Android runtime behavior still needs device verification.


## Superseded finding — v34 review
A later end-to-end routing review found that the session-handle correction above was not sufficient to guarantee the normal Android chat used the tested CLI command. `runOpenCodeAndroidLocal()` attempted the AntiGem bridge before `runOpenCodeAndroidLocalOnce()`. That bridge starts a separate `opencode serve` process and injects its own `OPENCODE_CONFIG`, so regular chats could bypass the Termux `opencode run --format json` path. See `OPENCODE-TERMUX-DIRECT-CLI-FIX-V34.md`; v34 makes the Termux CLI runner the primary route for ordinary Android OpenCode chat.
