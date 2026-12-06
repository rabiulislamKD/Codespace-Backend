# Phase 17 — Test Report

## 1. Evidence

- Root causes confirmed by reading the real `/info` producer, `codespace_runtime_check` formatter, agent guidance string and OpenCode status implementation.
- New test suite exercises the version-extraction helper with real `/info`-shaped objects and statically verifies all three repairs.
- All Phase 11–16 regression suites and the full JS suite are rerun; Kotlin compiles via `assembleDebug`.

## 2. Dedicated suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase17-runtime-report.test.js
```

Result: **5 tests, 5 pass, 0 fail**.

## 3. Regression

| Suite | Result |
| --- | --- |
| Phase 11–16 combined | **68 tests, 68 pass, 0 fail** |
| Full CodeSpace JS suite | **381 tests, 381 pass, 0 fail** (clean post-build rerun) |

## 4. Build

- `gradle assembleDebug --no-daemon --offline` → **BUILD SUCCESSFUL in 5m 2s**, 50 tasks executed. APK = **65,405,422 bytes**. The first attempt failed only because the fresh tree lacked the pinned Node.js Mobile runtime and the download timed out; verified cached artifacts from Phase 16 were copied in and the build then succeeded offline with no network.
- `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` → **BUILD SUCCESSFUL in 45s**; bridge hash verified; archive = **668,230 bytes**.

## 5. Not claimed

No live app UI, provider/model turn, permission dialog or physical device app workflow was newly verified in Phase 17. Phase 16 acceptance classifications remain unchanged; this phase only repairs reported formatting/guidance/status defects.
