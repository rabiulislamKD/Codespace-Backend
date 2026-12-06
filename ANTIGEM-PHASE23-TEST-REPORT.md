# Phase 23 — Test Report

## 1. Evidence classes

- Automated source/regression tests: run on device shell.
- Real capability detection implementation: verified by tests, not by app UI.
- App chat/UI tests: BLOCKED (no ADB/UI automation).

## 2. Dedicated suite

Result: **9 tests, 9 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–22 combined | **111 tests, 111 pass, 0 fail** |
| Full CodeSpace JS suite | **428 tests, 428 pass, 0 fail** (clean run after device-load timing flakes; child-process timeouts raised to 300 s for robustness) |

## 4. Build and release

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 14m 33s**, 50 tasks executed. APK = **65,416,246 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 54m 29s** (device under heavy load); bridge hash verified; GPL archive = **724,562 bytes**.
- Upstream pin `3cd7110…` and bridge SHA-256 unchanged; no credential exposed; CLI compatibility routes and Phase 21 native-auth path intact.

## 5. Not claimed

No app-level chat execution, streaming, cancellation or permission dialog was verified from this sandbox.
