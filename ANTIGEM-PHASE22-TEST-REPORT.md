# Phase 22 — Test Report

## 1. Evidence classes

- **Source audit (PASS):** pinned upstream implementation of the ~400 MB rootfs, URLs, size, extraction and integrity behavior.
- **Capability comparison (PASS):** CodeSpace existing runtime inventory with exact source references.
- **Runtime/download tests:** NOT APPLICABLE — no rootfs download/install was performed by design.
- **Regression suites:** Phase 11–21 and full JS suite.

## 2. Dedicated suite

Result: **7 tests, 7 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–21 combined | **104 tests, 104 pass, 0 fail** |
| Full CodeSpace JS suite | **419 tests, 419 pass, 0 fail** |
| Rootfs download/extract/install | **NOT APPLICABLE** — deliberately not performed |

## 4. Build and release

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 5m 30s**, 50 tasks executed. Built APK is 65,409,882 bytes; **not published as `CodeSpace-AntiGem-Phase22.apk`** because no runtime code change was justified.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 50s**; bridge hash verified; GPL archive = **711,978 bytes**.
- Upstream pin `3cd7110…` and bridge SHA-256 unchanged; no credential found in source/reports; Phase 21 OpenCode path untouched.

## 5. Not claimed

No full Linux environment is claimed to exist inside CodeSpace. Termux is not equivalent to a complete Linux userspace; the matrix records this honestly.
