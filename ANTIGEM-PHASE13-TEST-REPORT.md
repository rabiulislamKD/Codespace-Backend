# AntiGem × CodeSpace Phase 13 — Test Report

Date: 2026-11-24
Working tree: `/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase13`
Upstream pin: `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`
Bridge SHA-256: `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`

## 1. Test philosophy

Phase 13 separates **verifiable source/build facts** from **device behavior**. Static audits inspect the real Kotlin/C++/JS sources and the pinned upstream commit. The new test suite executes the Phase 12 regression suite as a real child process with `NODE_TEST_CONTEXT`/`NODE_TEST_REPORTER` removed. No agent reply, tool name or test double is counted as proof of a real Android PTY. All device-dependent checks are listed as pending in `ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md`.

## 2. Dedicated Phase 13 suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase13-terminal-parity.test.js
```

Result: **12 tests, 12 pass, 0 fail** (14.61 s).

| Test | What it proves |
| --- | --- |
| pinned upstream + bridge hash | Real git HEAD and real binary SHA-256 are unchanged |
| terminal routes | `/term/signal`, `/term/cancel`, `/term/kill`, `/term/info` extend existing APIs; no second `NativePty`, no second terminal data class, no listener |
| signal schema | SIGINT/SIGTERM/SIGKILL/CTRL+C mapping matches upstream `terminal_kill_process`; approval required; JS uses `/term/signal` |
| environment handling | `startWithEnv` used, inherited `environ` copy removed, sensitive keys rejected, `/run` applies env |
| session metadata | upstream-compatible fields present in `/term/info` and `/term/list` |
| lifecycle | forkpty, PDEATHSIG, 128+signal exit codes, path jail, 8-session cap, orphan cleanup/reaping preserved |
| resize/ANSI/streaming | `TIOCSWINSZ`, xterm resize, polling/SSE, ANSI strip, TERM/COLORTERM preserved |
| no UI/voice/auto-approval | no microphone/speech/getUserMedia; single kill control; no auto approval in new code |
| compatibility | composer intent routing, Phase 12 bridge-only guard, `/opencode/run` and `/phase12/*` intact |
| GPL archive | Phase 13 name plus all modified sources/reports included |
| honesty | matrix and checklist explicitly include partial/missing/pending statuses |
| Phase 12 regression | real child run: 11 tests, 11 pass, 0 fail |

## 3. Regression suites

| Suite | Result |
| --- | --- |
| Phase 12 dedicated suite (standalone) | **11 tests, 11 pass, 0 fail** |
| Phase 11 reliability suite | **17 tests, 17 pass, 0 fail** |
| Full CodeSpace JS suite | **348 tests, 348 pass, 0 fail** after the APK build; the only pre-build failure was the build-artifact-dependent Termux manifest check |

## 4. Android build and GPL archive

Debug APK command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle assembleDebug --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 8m 51s**, 50 actionable tasks executed. Kotlin and the modified JNI PTY source compiled; APK `app/build/outputs/apk/debug/app-debug.apk` is **65,330,142 bytes**. The existing non-fatal NDK `llvm-strip` warnings on this Android host are unchanged from Phase 12; libraries are packaged unstripped.

GPL archive command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 47 s**; bridge verification confirmed the pinned hash. Archive `app/build/gpl/CodeSpace-AntiGem-Phase13-GPL-source.zip` is **558,065 bytes**.

A full-suite run concurrent with the GPL Gradle task produced one timing-flaky failure in `opencode-tap-selection-v42.test.js` (60 ms UI settle timeout under load). A clean rerun after Gradle finished passed all 348 tests; this is recorded as an environment timing artifact, not a Phase 13 regression. Device-dependent verification remains pending regardless of build success.

## 5. Security checks actually exercised

- Pinned bridge hash verified by the new suite and Gradle verification task.
- No inherited app environment copied into the PTY child; sensitive variable names rejected.
- New signal endpoint requires explicit native approval; no `always` auto-approval added.
- No new socket/server or remote fallback in Phase 13 code.
- UI file audited: no new controls, voice/microphone code or layout changes.
- Phase 12 engine and CLI routes unchanged in behavior.

## 6. Not verified (device-dependent)

No physical ARM64 Android device was available. Not claimed: live PTY input/output, real ANSI/full-screen rendering, concurrent session behavior, background/orphan cleanup, resize via IME, live SSE/permission dialog, live model turn, APK install/launch. See the device checklist for the exact acceptance steps.
