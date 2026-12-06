# Phase 15 — Capability Parity Matrix (final closure audit)

Baseline: Phase 14 matrix. Upstream pin `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`; bridge SHA-256 `1729db4a…9014`. Status labels: **Fully implemented**, **Partially implemented**, **Missing**, **Mocked/simulated**, **Implemented but disconnected**, **Implemented but failing**, **Not applicable on Android**, **PENDING DEVICE**.

| Capability | Phase 15 status | Evidence / blocker |
| --- | --- | --- |
| Pinned bridge startup/shutdown/loopback/auth | **Fully implemented — REAL DEVICE VERIFIED** | Phase 14/15 real binary smoke; loopback bind, 401/503 auth behavior, graceful shutdown and port release |
| OpenCode relay/SSE route envelope compatibility | **Fully implemented — REAL DEVICE VERIFIED (route/auth)** | `/api/opencode/x/event` auth/envelope path exercised; live event stream with a real model **PENDING DEVICE** |
| Native PTY creation, I/O, env, signals, exit codes, resize | **Fully implemented (source/build + executable self-test)** | Phase 13 code; Phase 15 `/dev/phase15-selftest` drives real `localTerminal*` functions; actual UI keystrokes/ANSI **PENDING DEVICE** |
| Multiple sessions / background / cancellation | **Fully implemented (source/build + self-test design)** | Self-test starts two real PTYs and cancels a real background `/run`; device execution **PENDING DEVICE** |
| Persistent sessions | **Partially implemented** | Phase 14 metadata + stale-process reconciliation; PTY fds cannot survive app death; no tmux introduced |
| Stale-process recovery | **Fully implemented (source verified)** | `/proc/cwd` + `/proc/cmdline` match before signal; self-test includes a reconcile step |
| Approval audit / permission state / workflow status | **Fully implemented** | Phase 14 headless routes; self-test exercises all three |
| Real OpenCode terminal tool call | **Partially implemented / PENDING DEVICE** | OpenCode CLI owns tool execution; no MCP terminal server in CodeSpace; requires real provider/model and UI |
| Tool registration/discovery / unified ToolCall UI | **Partially implemented** | Go declarations are system-prompt text; no Android generic registration API; no new duplicate registry added |
| Context/conversation handling | **Partially implemented** | Session IDs + Phase 12 real project context; no persistent memory (privacy/retention decision) |
| Browser/network tools from upstream MCP | **Partially implemented** | CodeSpace browser exists; upstream 17-tool MCP not integrated to avoid duplicate privileged surface |
| Git workflows | **Fully implemented (CodeSpace routes)** | JGit-backed `/git/*`; no upstream generic endpoint exposure |
| Checkpoints/snapshots | **Partially implemented** | Local history + Phase 12 app-private snapshots; no automatic per-turn checkpoints |
| Upstream terminal MCP server / tmux / SSH | **Implemented upstream / Missing in CodeSpace (deliberate)** | Would duplicate architecture or require unavailable environment |
| AGY `/api/abort`, `/api/models`, `/api/quotas` | **Mocked upstream** | Upstream stubs; not treated as real |
| Bundled Bash runtime | **Implemented but disconnected** | No Gradle asset/task; `/system/bin/sh` is honest fallback |
| `/perm/set` | **Missing (deliberate)** | Settings remain in existing UI |
| App installation / UI interaction in this sandbox | **Blocked** | SELinux prevents system_server reading APK from this UID; `INJECT_EVENTS` denied; `uiautomator`/`screencap` unavailable |
| App-level terminal/model/permission/streaming device tests | **PENDING DEVICE** | Exact procedure in `ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md` |

No capability was declared complete on the basis of a mock. The only new executable integration surface is a debug-only self-test that calls real application code.
