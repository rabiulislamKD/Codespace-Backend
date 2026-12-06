# Phase 16 — Test Report

Date: 2026-11-25

## 1. Evidence classes

- **Device-executed PASS:** real bridge binary on ARM64 Android 14 on a free loopback port (health/auth/relay/SSE route/shutdown evidence in the acceptance report).
- **Automated regression:** Node test suites, including a real bridge smoke in the Phase 14 suite.
- **Static audits:** source/artifact verification only; never counted as device PASS.
- **BLOCKED / NOT TESTED:** app-level workflows requiring install, UI, provider or ADB; listed in the device acceptance report.

## 2. Dedicated Phase 16 suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase16-final-acceptance.test.js
```

Result: **7 tests, 7 pass, 0 fail**, including a real device-executed bridge smoke on a free loopback port (health 200, unauth 401, auth 503, shutdown 200, port released).

## 3. Regression suites

| Suite | Result |
| --- | --- |
| Phase 11 reliability | **17/17 pass** |
| Phase 12 autonomous repair | **11/11 pass** |
| Phase 13 terminal parity | **12/12 pass** |
| Phase 14 device validation | **12/12 pass** |
| Phase 15 app integration | **9/9 pass** |
| Combined Phase 11–15 run | **61 tests, 61 pass, 0 fail** |
| Full CodeSpace JS suite | **376 tests, 376 pass, 0 fail** |

## 4. Build and release validation

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 14m 20s**, 50 tasks executed. APK `app/build/outputs/apk/debug/app-debug.apk` = **65,344,811 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 50s**; bridge verification confirmed `1729db4a…9014`. GPL archive = **600,541 bytes**.
- Upstream HEAD `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed` verified.
- Bridge binary verified SHA-256 `1729db4a…9014`, ELF64 AArch64 (`e_machine=0xb7`) on `arm64-v8a` device.
- APK package/version from bundled `AndroidManifest.xml`: `com.codespace.android`, `3.19.1-android-v47.7`, `lib/arm64-v8a/libcodespace_pty.so` present.
- No credential/secret leak scan performed on a live model turn (BLOCKED); static invariant audits passed.
- CLI routes and provider configuration code unchanged; no version identity change made.

## 5. Not claimed

App install/launch UI, real model turns, permission dialogs, live SSE payloads, SAF workflows and restart recovery are not claimed as verified. See `ANTIGEM-PHASE16-DEVICE-ACCEPTANCE-REPORT.md` and `ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md`.
