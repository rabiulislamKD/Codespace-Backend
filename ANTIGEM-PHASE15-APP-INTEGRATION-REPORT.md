# Phase 15 — App Integration Report

## 1. Starting point

Phase 15 source is the Phase 14 full-source archive. Phase 11/12/13/14 code, bridge, UI, providers, credentials and GPL notices were preserved. Upstream HEAD verified `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`.

## 2. APK install/launch findings

The installed CodeSpace package was discovered via `pm path com.codespace.android`, and `am start -n com.codespace.android/.MainActivity` returned no error. However, no UI evidence could be obtained: input injection requires `INJECT_EVENTS`, `uiautomator` cannot start `app_process`, `screencap` yields zero bytes, and `pm dump` is denied.

Replacing the APK is impossible from this sandbox: direct `pm install` and `install-write` fail because system_server cannot read files under `fuse`, `app_data_file` or `media_rw_data_file` contexts owned by this UID; session-based stdin reverse mode is shell-only. Exact commands and errors are recorded in `ANTIGEM-PHASE15-DEVICE-TEST-REPORT.md`.

Therefore **full app-level validation is not claimed**.

## 3. Executable app-code integration self-test

A debug-only headless endpoint `/dev/phase15-selftest` was added to the existing `MainActivity` dev-endpoint router. It calls the real local implementations and returns structured results:

- `secret_env_rejected` — calls `terminalEnvEntries()` with `API_KEY`; must reject.
- `permission_state`, `workflow_status`, `audit_list` — real Phase 14 headless routes.
- `terminal_real_operations` — `localTerminalStart` with a safe `P15_PROBE` env, `localTerminalWrite` of `echo P15_OK`, polling `localTerminalRead`, `localTerminalResize`, `localTerminalInfo`, and `localTerminalStop`.
- `multiple_sessions` — two real PTY sessions visible in `localTerminalList()`.
- `background_cancellation` — `/run` background `sleep 8` cancelled via `localTerminalSignal(SIGINT)`; verifies `exited` and real exit code.
- `stale_process_reconciliation` — `phase14ReconcileTerminals()`.

The self-test never changes permission mode. If the mode is not `all`, privileged steps return `skipped:true` with the reason that approval is required; they are never reported as passed. In `all` mode (a user choice in the existing UI), the same steps execute real terminal code. This gives an executable integration target for instrumentation tests without adding any UI control.

## 4. Gap closure in this phase

- Added the self-test endpoint while preserving the UI and existing architecture.
- Updated GPL archive name/contents for all Phase 15 reports and modified sources.
- Updated all prior archive-name regression assertions for Phase 15.
- Provided a precise manual acceptance checklist for every remaining device-only app workflow.

## 5. Preserved behavior

No new terminal engine, bridge, MCP server, remote fallback, credential change, voice feature, visible control or automatic approval. CLI compatibility routes, Phase 12 repair engine, Phase 13 signal/env/metadata and Phase 14 audit/reconciliation remain intact.

## 6. Honest limitations

Live OpenCode tool discovery/execution with a real model, app permission dialogs, live SSE streaming/reconnect, ANSI/full-screen terminal rendering, SAF document workflows and app restart recovery still require a device with ADB/UI access. See the manual acceptance checklist.
