# AntiGem × CodeSpace Phase 14 — Test Report

Date: 2026-11-25

## 1. Test evidence classes

- **Real device evidence:** the pinned bridge binary was executed on the physical ARM64 Android 14 device; `GET /api/health` → `200`, unauthenticated relay/SSE → `401`, framed-header authenticated relay/SSE → `503` (OpenCode disabled), `POST /api/shutdown` → `200`, and the port was refused afterward. Full log facts are in `ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md`.
- **Real regression evidence:** the full CodeSpace JS suite and Phase 11/12/13 suites are executed with Node's real test runner.
- **Static source evidence:** Kotlin/C++/JS audits verify routes, permission paths and safety guards. These are not claimed as device behavior.
- **Pending device evidence:** CodeSpace UI/PTY interaction, model turns and permission dialogs are explicitly pending.

## 2. Dedicated Phase 14 suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase14-device-validation.test.js
```

Result: **12 tests, 12 pass, 0 fail**. One test is a real on-device smoke of the pinned bridge binary (loopback bind, framed-header auth, relay/SSE route auth, graceful shutdown and real port release); the remainder are real source/config audits.

## 3. Regression suites

| Suite | Result |
| --- | --- |
| Phase 11 reliability | **17/17 pass** |
| Phase 12 autonomous repair | **11/11 pass** |
| Phase 13 terminal parity | **12/12 pass** |
| Combined Phase 11+12+13 run | **40 tests, 40 pass, 0 fail** |
| Full CodeSpace JS suite | **360 tests, 360 pass, 0 fail** (final clean run after both Gradle tasks) |

## 4. Android build

Debug APK command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle assembleDebug --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 54 s** on the final foreground run (the earlier compile had already completed; final run reported 2 tasks executed and 48 up-to-date). APK `app/build/outputs/apk/debug/app-debug.apk` is **65,341,995 bytes** and is newer than all modified Kotlin/JS sources. No Phase 14 Kotlin or JNI compile error was reported.

GPL archive command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 2m 40 s**; bridge verification confirmed the pinned hash. Archive `app/build/gpl/CodeSpace-AntiGem-Phase14-GPL-source.zip` is **577,621 bytes**.

## 5. Not verified

App-level PTY interaction, terminal tool calls through a live OpenCode CLI/model, SSE streaming with a live provider, permission dialogs, SAF document behavior, app restart recovery and APK UI launch remain pending; see `ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md`.
