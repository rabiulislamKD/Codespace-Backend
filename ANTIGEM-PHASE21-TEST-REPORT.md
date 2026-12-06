# Phase 21 — Test Report

## 1. Evidence

- Real CLI execution on ARM64 Android: version, native auth list, model listing, and a real free-model inference with structured JSONL output.
- Static audits: launcher path, Phase 20 auth repairs, no secret leakage, CLI compatibility.
- Regression suites: Phase 11–20 and full JS suite.
- App chat-path tests: BLOCKED (no UI automation); see `ANTIGEM-PHASE21-DEVICE-CHECKLIST.md`.

## 2. Dedicated suite

Result: **9 tests, 9 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–20 combined | **95 tests, 95 pass, 0 fail** |
| Full CodeSpace JS suite | **412 tests, 412 pass, 0 fail** |
| Real CLI inference | **PASS** — exit 0, session `ses_dea89a0fdffeeo6sQJDcXic8OY`, text `OK` |

## 4. Build and release

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 4m 31s**, 50 tasks executed. APK = **65,409,882 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 3m 38s**; bridge hash verified; GPL archive = **702,927 bytes**.
- Upstream pin and pinned bridge SHA-256 unchanged; no credential found in source/reports; CLI compatibility routes intact.

## 5. Not claimed

No app UI, in-chat streaming, in-app cancellation, or permission dialog was verified from this sandbox. No mocked inference was used.
