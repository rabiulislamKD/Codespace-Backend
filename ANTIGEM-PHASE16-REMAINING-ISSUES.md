# Phase 16 — Remaining Issues

## 1. Environment blockers (not product defects)

| Issue | Evidence | Impact |
| --- | --- | --- |
| Cannot install the built APK | `pm install` / `install-create` / `install-write` fail due SELinux contexts (`fuse`, `app_data_file`, `media_rw_data_file`); stdin reverse mode is shell-only | Phase 16 APK cannot be installed from this sandbox |
| No UI evidence | `INJECT_EVENTS` denied; `uiautomator` cannot start `app_process`; `screencap` returns zero bytes; `pm dump` denied | No app-level PASS classification possible |
| Required port 18764 occupied | `net.Server.listen(18764,'127.0.0.1')` → `EADDRINUSE`; TCP connect succeeds but no HTTP response; owning process belongs to another UID and cannot be inspected/stopped from here | App-mediated bridge on the required port is BLOCKED |
| No provider/model turn | No configured provider usable from this sandbox | Real AI session, streaming and tool-call tests are NOT TESTED |

## 2. Known product limitations (documented, not regressions)

- Terminal sessions are not reattached after Android process death; only metadata reconciliation exists.
- Upstream terminal MCP server, tmux and SSH terminals are not integrated in CodeSpace Android.
- Bundled Bash runtime is disconnected from the Gradle asset pipeline; `/system/bin/sh` is the fallback.
- `/perm/set` is intentionally absent; settings remain in the existing UI.
- Unified upstream ToolCall UI, persistent agent memory and plugin marketplace are not integrated.
- AGY `/api/abort`, `/api/models` and `/api/quotas` are upstream stubs and are not treated as real.

## 3. Defects fixed in Phase 16

None. No reproducible product defect was found; the port-18764 condition is an environment blocker, not a CodeSpace defect. Release metadata and regression assertions were updated for Phase 16 only.

## 4. Required next action

Run `ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md` on a device with ADB/UI access, attach evidence, and reclassify each BLOCKED/NOT TESTED workflow. Full device validation cannot be claimed until all 21 workflows have real PASS evidence.
