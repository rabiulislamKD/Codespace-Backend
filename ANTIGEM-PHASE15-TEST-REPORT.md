# Phase 15 — Test Report

Date: 2026-11-25

## 1. Evidence separation

- **Unit/static audits:** real source/config inspection of Kotlin, JS, Gradle and reports.
- **Integration evidence:** real child execution of the Phase 14 suite, which itself drives the pinned bridge binary on this ARM64 device.
- **Executable app-code target:** debug-only `/dev/phase15-selftest` calls real terminal functions; results depend on device permission mode and are not mocked here.
- **Instrumentation/manual tests:** precise procedure in `ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md`; pending in this sandbox.
- **Skipped/pending items are never counted as passed.**

## 2. Dedicated Phase 15 suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase15-app-integration.test.js
```

Result: **9 tests, 9 pass, 0 fail**.

## 3. Regression suites

| Suite | Result |
| --- | --- |
| Phase 11 reliability | **17/17 pass** |
| Phase 12 autonomous repair | **11/11 pass** |
| Phase 13 terminal parity | **12/12 pass** |
| Phase 14 device validation (real bridge smoke) | **12/12 pass** |
| Combined Phase 11+12+13+14 run | **52 tests, 52 pass, 0 fail** |
| Full CodeSpace JS suite | **369 tests, 369 pass, 0 fail** (final clean run after both Gradle tasks) |

## 4. Build

Debug APK command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle assembleDebug --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 1m 2s** on the definitive foreground run (2 tasks executed, 48 up-to-date). APK `app/build/outputs/apk/debug/app-debug.apk` is **65,344,811 bytes** and is newer than the modified `MainActivity.kt`.

GPL archive command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 44 s**; bridge verification confirmed the pinned hash. Archive `app/build/gpl/CodeSpace-AntiGem-Phase15-GPL-source.zip` is **590,115 bytes**.

## 5. Not verified

App installation, UI interaction, live model turns, permission dialogs, SSE streaming with a provider, SAF workflows and app-restart recovery remain pending; see `ANTIGEM-PHASE15-DEVICE-TEST-REPORT.md` and the manual checklist.
