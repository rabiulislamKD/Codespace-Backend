# Phase 19 — Device Test Report

Date: 2026-11-25
Device: Infinix X6881, Android 14, `arm64-v8a` (observed via `getprop`).
Starting source: Phase 18 full source. Upstream pin `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`; bridge SHA-256 `1729db4a…9014`.

## 1. Classification summary

| Status | Count |
| --- | --- |
| PASS | 6 |
| FAIL | 0 |
| BLOCKED | 13 |
| NOT TESTED | 6 |
| Total | 25 |

**PASS requires real device execution evidence. BLOCKED and NOT TESTED are never counted as PASS.**

## 2. PASS workflows (real device evidence)

| # | Workflow | Evidence |
| --- | --- | --- |
| 1 | Port 18764 bind availability | `net.Server.listen(18764,'127.0.0.1')` → `BIND FREE` |
| 2 | Bridge loopback bind on 18764 | `loopback_log=true` with `--bind 127.0.0.1 -p 18764` |
| 3 | Health endpoint | `health=200` |
| 4 | Dynamic auth on relay/SSE | unauth `401`; framed header `x-ag<token>_9qx` → `503 disabled` |
| 5 | Graceful shutdown + port release | `shutdown=200`, `health_after=0`, `stopped_log=true` |
| 6 | Pinned binary identity | SHA-256 `1729db4a…9014`; ELF64 AArch64 confirmed in prior phases and unchanged |

Full evidence is in `ANTIGEM-PHASE19-PORT-18764-DIAGNOSTIC.md`.

## 3. BLOCKED workflows

- App-mediated bridge start on 18764 (no UI automation; app does not auto-start bridge on launch).
- Attribution of the earlier EADDRINUSE listener to a PID/process (other UID; `/proc/net`, `fuser` denied; no adb).
- In-app `codespace_runtime_check` runtime identity agreement.
- In-app `/info`, `/codespace/install-location`, `/workflow/diagnostics`, `/tools/installed`, `/dev/*`, `/ext/package/inspect` tool runs.
- In-app `run_tests` execution and approval-denial behavior.
- In-app `get_diagnostics` execution and missing-script result.
- In-app `lint_project` execution and missing-script result.
- Real OpenCode session start, model turn and streamed output.
- Real tool calls/terminal execution initiated by an OpenCode agent.
- App terminal PTY input, output, ANSI, resize, signals, cancellation, isolation.
- Permission approval/denial dialogs for terminal, file, network, browser and Git.
- SSE reconnect, bridge-restart recovery and Stop during live response.
- SAF folder selection and authorized file read/write.

## 4. NOT TESTED workflows

- Correct provider/model selection for a live turn.
- Multi-session OpenCode message/event isolation.
- Multiple concurrent terminal sessions with output association.
- App background/foreground output continuity.
- App restart with stale-process reconciliation.
- Permission denial in concurrent agent sessions.

## 5. FAIL workflows

No workflow was executed and failed. **FAIL count: 0.**

## 6. Conclusion

The project is **not fully device-validated**. Only bridge-level workflows on the required port passed. App-level workflows remain BLOCKED or NOT TESTED because this sandbox cannot install/launch the built APK, inject input, dump UI, read logs across UIDs, or run a live provider turn. See `ANTIGEM-PHASE19-MANUAL-ACCEPTANCE-RESULTS.md`.
