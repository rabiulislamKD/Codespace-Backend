# Phase 24 — Test Report

## 1. Evidence classes

- **PASS** — upstream pin, bridge hash, source audit, seven targeted repairs, automated suites, build.
- **FAIL** — none.
- **BLOCKED** — all real app/UI chat, permission, streaming, cancellation, session isolation, SAF and restart tests.
- **NOT TESTED** — live provider/model turn through app UI (CLI-level pass from Phase 21 is not an app pass).
- **NOT APPLICABLE** — new Linux rootfs, voice/speech features (deliberately absent).

## 2. Dedicated suite

Result: **10 tests, 10 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–23 combined | **120 tests, 120 pass, 0 fail** |
| Full CodeSpace JS suite | **438 tests, 438 pass, 0 fail** |

## 4. Build and release

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL** (final incremental run 1m 23s; full build 7m 54s). APK = **65,431,562 bytes**.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 45s**; bridge hash verified; GPL archive = **734,915 bytes**.
- Upstream pin and bridge SHA-256 unchanged; no credential exposed; CLI compatibility and Phase 21–23 behavior preserved.

## 5. App-level status

All app/UI rows in `ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md` remain **BLOCKED**. No shell or CLI result was counted as an app-level PASS.
