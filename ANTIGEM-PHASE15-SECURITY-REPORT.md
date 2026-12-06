# Phase 15 — Security Report

## 1. APK installation / launch access

- Direct `pm install` failed because system_server cannot read APKs from `fuse`, `app_data_file` or `media_rw_data_file` paths owned by this untrusted app UID.
- Session-based install created a session only with `-i com.tom.rv2ide`, but `install-write` still failed on path reads; stdin reverse mode is shell-only. Session was abandoned.
- `am start -n com.codespace.android/.MainActivity` was accepted, but no UI evidence could be captured (`INJECT_EVENTS` denied, `uiautomator` unavailable, `screencap` returned zero bytes, `pm dump` denied).
- No credential, key or token was used, rotated or exposed during these attempts.

## 2. Self-test safety

- `/dev/phase15-selftest` is debug-only (`BuildConfig.DEBUG`).
- It never changes the permission mode. If the mode is not `all`, privileged terminal/command steps are returned as `skipped`, never `ok`.
- The environment probe uses only a harmless `P15_PROBE=ok`; the secret-rejection step uses the literal key `API_KEY` with value `x` only to verify rejection, and no value is persisted or logged.
- The self-test does not modify workspace files, change settings, contact the network, or start an MCP server.
- It calls existing approval-gated functions; any approval denial is reported as a step failure/skip, not bypassed.

## 3. Preserved controls

- Phase 13 signal endpoint still requires explicit approval; no `always` reply was added to OpenCode permission handling.
- Phase 14 redacted audit remains path/credential-free; `/audit/list` exposes only action, decision, mode and timestamp.
- Fresh PTY environment still rejects sensitive variable names; no inherited app environment is copied.
- Loopback-only bridge binding and framed dynamic auth unchanged; Phase 14 real-device evidence remains valid.
- CLI compatibility routes and Phase 12/13/14 behavior preserved.

## 4. Not verified through a live app UI

Permission dialogs, denial flows, live log secret scanning, browser/network/Git approvals, SSE reconnect and cancellation during a live model turn require a device with ADB/UI access. They are listed in the manual acceptance checklist and are **not** claimed as passed.
