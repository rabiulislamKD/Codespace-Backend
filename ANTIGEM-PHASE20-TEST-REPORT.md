# Phase 20 — Test Report

## 1. Evidence classes

- Real CLI execution: `--version`, `models`, `service start`, `run` attempts with captured errors.
- Static audits: version path, error classification, credential handling, CLI routes.
- Regression suites: Phase 11–19 and full JS suite.
- Not claimed: live successful free-model inference, provider auth validation or quota state.

## 2. Dedicated suite

Result: **9 tests, 9 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–19 combined | **86 tests, 86 pass, 0 fail** |
| Full CodeSpace JS suite | **403 tests, 403 pass, 0 fail** (clean run after several device-load timing flakes in unrelated UI tests) |
| Real CLI version/model/auth checks | version `v2`; `opencode models` lists free models; `opencode auth list` detects native session without secrets |

## 4. Release verification

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 11m 30s**, 50 tasks executed. APK = **65,409,882 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 44s**; bridge hash verified; GPL archive = **695,252 bytes**.
- Upstream pin `3cd7110…` and bridge SHA-256 unchanged; CLI version identity unchanged; no credential rotated or exposed.

## 5. Not verified

A real successful free-model inference request was not achieved; the local OpenCode service requires a password unavailable in this sandbox. Provider quota exhaustion was not observed and is not claimed. No credential was exposed or rotated.
