# Phase 19 — Test Report

## 1. Evidence

- Real device re-test of port 18764 and bridge acceptance (PASS evidence in `ANTIGEM-PHASE19-PORT-18764-DIAGNOSTIC.md`).
- Static verification of Phase 18 routing/dev-tool changes and Phase 19 reports.
- Real regression suites and full JS suite executed in the device shell.
- App-level workflows requiring UI/provider access are BLOCKED or NOT TESTED and are not counted as PASS.

## 2. Dedicated suite

Result: **7 tests, 7 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–18 combined | **79 tests, 79 pass, 0 fail** |
| Full CodeSpace JS suite | **394 tests, 394 pass, 0 fail** |

## 4. Release verification

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 9m**, 50 tasks executed. APK = **65,408,154 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 1m 16s**; bridge verification confirmed `1729db4a…9014`. GPL archive = **682,989 bytes**.
- Upstream HEAD `3cd7110…` and bridge SHA-256 unchanged; APK identity/ABI unchanged from Phase 18 (`com.codespace.android`, `3.19.1-android-v47.7`, ARM64).
- No credential/secret was rotated or exposed; static scans passed. CLI compatibility routes unchanged.

## 5. Not claimed

No in-app `codespace_runtime_check`, live OpenCode turn, permission dialog, SSE payload, SAF or app-restart test was executed here. See `ANTIGEM-PHASE19-DEVICE-TEST-REPORT.md`.
