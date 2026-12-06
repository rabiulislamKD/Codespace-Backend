# Phase 19 — Remaining Issues

## 1. Environment blockers (not product defects)

- APK install from this sandbox remains impossible: system_server cannot read APKs from `fuse`, `app_data_file` or `media_rw_data_file` paths owned by this UID; session reverse-mode is shell-only.
- UI input injection requires `INJECT_EVENTS`; `uiautomator` cannot start `app_process`; `screencap` returns zero bytes; `pm dump` is denied.
- No live provider/model turn is available from this sandbox; OpenCode CLI used by the app lives under Termux.
- The earlier `18764` EADDRINUSE listener belonged to another UID/process and could not be attributed or stopped here. On Phase 19 re-test the port was free and the pinned bridge passed all loopback/auth/shutdown checks.

## 2. Documented product limitations

- App-mediated bridge start/stop is not automatic on launch; it is UI-driven.
- Android Local dev tools do not have desktop linters/type-checkers; Phase 18 now delegates to real `package.json` scripts where present and honestly reports when none exist.
- Editable CodeSpace source is not shipped inside the APK; the source folder must be opened as workspace.
- Terminal sessions are not reattached after process death; Phase 14 metadata reconciliation is the supported behavior.
- Upstream terminal MCP/tmux/SSH features are not integrated in CodeSpace Android.
- AGY `/api/abort`, `/api/models`, `/api/quotas` are upstream stubs; not treated as real.
- Bundled Bash runtime remains disconnected; `/system/bin/sh` fallback is honest.

## 3. Defects fixed in Phase 19

None. The `18764` blocker was transient/environmental; no reproducible product defect was found. Source changes in Phase 19 are limited to GPL archive identity, Phase 19 reports and regression assertions.

## 4. Required next action

Run `ANTIGEM-PHASE19-MANUAL-ACCEPTANCE-RESULTS.md` with ADB/UI access and reclassify every BLOCKED/NOT TESTED workflow. Full device validation cannot be claimed until all mandatory workflows have real PASS evidence.
