# Phase 18 — Test Report

## 1. Evidence

- Root cause confirmed by comparing routing regexes in `03-bridge-client.js` with the endpoint list in `codespace_runtime_check` and the native route table in `MainActivity.kt`.
- New suite verifies the device-owned routing pattern, native endpoint presence, dev-tool terminal delegation, approval requirement and absence of fake success.
- All Phase 11–17 suites and the full JS suite are rerun; Kotlin compiles via `assembleDebug`.

## 2. Dedicated suite

Result: **6 tests, 6 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–17 combined | **73 tests, 73 pass, 0 fail** (one parallel-run timing flake in the Phase 14 bridge smoke was rerun cleanly; the same combined set then passed 73/73) |
| Full CodeSpace JS suite | **387 tests, 387 pass, 0 fail** |

## 4. Build

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 7m 7s**, 50 tasks executed. APK = **65,408,154 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 43s**; bridge hash verified; archive = **672,327 bytes**.

## 5. Not claimed

No live app UI, provider/model turn or permission dialog was newly verified from this sandbox. The routing repair addresses the reported mixed runtime identity; on-device confirmation still requires re-running `codespace_runtime_check` in the app.
