# CodeSpace v28 — SAF Recovery Hardening and v23–v27 Audit

Date: 2026-12-03

## Executive result

The accumulated v23–v27 changes were reviewed in the delivered v27 source. The core logic is present, and the available project verification scripts pass after correcting one stale verifier assertion. During the review, one real Kotlin type mismatch in the v27 cursor-backed SAF import was found and corrected; earlier source-pattern tests had not caught it. A restart-recovery gap in SAF export was also corrected.

This audit does **not** establish that the complete Android application builds or works on every SAF provider: no Gradle wrapper, Gradle executable, Android SDK, or device/provider test environment is available in this workspace.

## Audit of earlier fixes

### v23 — Git performance and bounded output
- Ahead/behind history walks use a 10,000-commit cap and report when counts hit the cap.
- Diff formatter output is bounded during formatting rather than only truncating after a full in-memory patch has been built.
- Git status reports when the file list has been truncated.
- `verify-android-git.cjs` passes 25/25.
- The 10,000 cap deliberately means very large ahead/behind counts can be lower bounds, not exact totals; the response metadata must be used to recognize that case.

### v24–v25 — Index and Explorer consistency
- The index tracks a change version so a workspace mutation during a build cannot publish that scan as fresh.
- The extracted index-state helper is exercised for unchanged builds, mutation during scanning, workspace switching/closing, and invalidation before the first build.
- Explorer refreshes use request/workspace generations so older directory responses and failures cannot overwrite newer state.
- Git branch changes and successful pulls refresh cached directory contents; status-only marker changes avoid unnecessary filesystem rescans.
- Tests cover these decision and request-ordering behaviors. They are controlled test harnesses, not a live filesystem stress test.

### v26–v27 — SAF execution mirror and cursor enumeration
- Import/export counts actual stream bytes rather than relying on provider-reported lengths.
- File, aggregate-byte, directory-depth, entry-count and file-count limits are enforced.
- SAF child enumeration uses `DocumentsContract` cursors rather than eagerly materializing `DocumentFile.listFiles()` results.
- Local mirror traversal is bounded and rejects symlinks and unsafe relative paths.
- **Audit finding:** v27's cursor visitor exposed the `WorkspaceSearchNode` interface, but a map/recursive function still required the concrete `SafWorkspaceSearchNode` type. That Kotlin mismatch was corrected in v28. The original source-pattern verifier did not detect it.

## v28 fixes

1. **Restart-safe sync-out reconciliation.** If the SAF write completed but the process stopped before the manifest advanced, the next sync recognizes that SAF already contains the local hash and reconciles the baseline without rewriting the file.
2. **Last-moment conflict recheck.** Existing SAF document bytes are re-read and compared with the expected original hash immediately before the write. A mismatch aborts instead of overwriting the changed document. SAF providers do not expose a portable atomic compare-and-swap operation, so this narrows but cannot mathematically eliminate all external-writer races.
3. **Bounded SAF path lookup.** Cursor-based lookup now stops after the 100,000-entry ceiling rather than scanning an unbounded directory.
4. **Mirror safety and metadata.** Local mirror enumeration is depth/entry/file capped; excluded build/dependency/VCS directories are not imported/exported; manifest size is capped at 16 MB; manifest/temp writes are unique and atomic where supported; symlink and duplicate-name checks are enforced.
5. **Deletion safety.** A manifest baseline is retained if removing an unchanged local file after a SAF deletion fails. User-created SAF files are not deleted by sync-out merely because the local mirror no longer contains them.
6. **Verifier correction.** `verify-android-folder-bridge.cjs` expected an obsolete `rootPath` variable even though `safeFile()` uses the canonical `root.path` containment guard. The assertion now checks the actual code; the production `safeFile()` implementation was not weakened.

## Verification actually run

- All 33 project verifier scripts (`verify-android-*.cjs`, plus `verify-bridge.cjs`): **33/33 scripts passed**.
- Focused Node regression suite covering SAF recovery, index freshness, Explorer request ordering, Git refresh, SAF safety and workspace initialization: **37/37 tests passed**.
- SAF execution verifier: **41/41 checks passed**.
- SAF pure Kotlin export-policy test: **8/8 cases passed**.
- Kotlin compile of `AndroidSafExecutionWorkspace.kt`, `SafWorkspaceSearchNode.kt`, and `SafExportPolicy.kt` against local Android API stubs: **passed**. This compile caught the earlier v27 type mismatch before the correction; it is a syntax/type smoke test, not an Android SDK compile.
- JavaScript syntax checks for the agent server, app bundles, SAF regression tests and folder bridge verifier: passed.
- ZIP integrity: to be checked after packaging.

## Not verified

- No `gradlew` wrapper or system `gradle` executable was found.
- No Android SDK `android.jar` was available; `local.properties` refers to a Windows SDK path not present in this environment.
- No Android Gradle build, APK build, emulator test, physical-device test, or real DocumentsProvider/SAF provider test was run.
- The full `npm test` suite was not run as part of this audit. The reported 37 tests are the focused regression set listed above, not the entire repository test suite.
- The 33 verifier scripts include static/source-contract checks; passing them does not prove runtime behavior on a device.

## Recommendation

Before relying on SAF execution for important projects, test sync-in, sync-out, interrupted writes, rollback, provider permission expiry, duplicate names, large folders, and provider-specific cursor behavior on at least one Android emulator and the target devices/storage providers. Keep automatic deletion propagation disabled.
