# AntiGem × CodeSpace Phase 14 — Capability Parity Matrix (closure audit)

Baseline: Phase 13 matrix + Phase 14 source. Upstream pin verified `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`. Bridge SHA-256 verified `1729db4a…9014`. Labels: **Fully implemented**, **Partially implemented**, **Missing**, **Mocked/simulated**, **Implemented but disconnected**, **Implemented but failing**, **Not applicable on Android**, **PENDING DEVICE**.

## 1. Terminal / PTY

| Capability | Phase 14 status | Evidence / remaining gap |
| --- | --- | --- |
| PTY creation, interactive I/O, ANSI, multiple sessions, cwd, env, foreground/background, process tracking, signals, exit codes, resize | **Fully implemented (source/build verified)** | `NativePty`, `native-pty.cpp`, Phase 13 `/term/*`; app-level interaction **PENDING DEVICE** |
| Secret-variable rejection | **Fully implemented (source verified)** | `terminalEnvEntries()` rejects sensitive names; fresh child env; **PENDING DEVICE** for runtime inspection |
| Persistent sessions | **Partially implemented** | Phase 14 persists metadata and reconciles stale processes; PTY fds cannot be reattached after app death; no upstream tmux restore introduced |
| Stale-process recovery | **Fully implemented (source verified)** | `/term/reconcile` + startup reconciliation; signals only PIDs whose `/proc/cwd` and `cmdline` match the recorded session; **PENDING DEVICE** with real app restart |
| Session cleanup | **Fully implemented (source/build verified)** | EOF reaps/stops orphan group, forgets metadata; explicit stop forgets metadata |
| Upstream terminal MCP server | **Implemented upstream / Missing in CodeSpace (deliberate)** | Adding a second MCP HTTP server would duplicate architecture; native `/term/*` provides equivalent behavior but is not agent-callable through MCP |
| Upstream tmux control mode / SSH terminals | **Not applicable on Android** | Requires tmux/SSH environment not present in CodeSpace Android Local; not faked |

## 2. Bridge / streaming / tools

| Capability | Phase 14 status | Evidence / remaining gap |
| --- | --- | --- |
| Bridge startup and graceful shutdown | **Fully implemented — REAL DEVICE VERIFIED** | Pinned binary executed on ARM64 Android 14; `/api/shutdown` returned 200 and port closed |
| Loopback-only binding | **Fully implemented — REAL DEVICE VERIFIED** | `--bind 127.0.0.1`, server log `running at http://127.0.0.1:…`; no non-loopback interface was available to probe |
| Dynamic authentication | **Fully implemented — REAL DEVICE VERIFIED** | unauth `401`; framed `x-ag<token>_9qx` accepted; token never placed in URL |
| OpenCode relay routes | **Fully implemented — REAL DEVICE VERIFIED (disabled-provider path)** | `/api/opencode/status` and `/api/opencode/x/event` reachable with correct auth and honest `503` when OpenCode disabled |
| SSE envelope compatibility | **Fully implemented — REAL DEVICE VERIFIED (route/auth)** | `/api/opencode/x/event` accepts `Accept: text/event-stream` and enforces auth; live event payload streaming **PENDING DEVICE** with real OpenCode/model |
| Reconnect, duplicate suppression, session isolation | **Partially implemented** | Phase 11 hardening present in Kotlin/JS; live reconnect and concurrent session isolation **PENDING DEVICE** |
| Agent terminal tool discovery/execution | **Partially implemented / blocked** | OpenCode CLI owns tool execution in the pinned bridge; CodeSpace does not host upstream MCP. Real agent tool call **PENDING DEVICE** with OpenCode CLI installed |
| Tool registration/discovery / Go scanner declarations | **Partially implemented** | Declarations are system-prompt text; no Android generic registration API; deliberately not reimplemented |
| Tool-call lifecycle / unified ToolCall UI | **Partially implemented** | Events and Phase 12 evidence verification exist; no upstream-style ToolCall model in CodeSpace UI |

## 3. Workspace / permissions / security

| Capability | Phase 14 status | Evidence / remaining gap |
| --- | --- | --- |
| App-private Local workspace terminal/file/build | **Fully implemented (source/build verified)** | workspace jail, `/run`, `/fs/*`, `/git/*`; runtime execution **PENDING DEVICE** |
| SAF workspace file operations | **Fully implemented (source verified)** | SAF file APIs preserved; PTY/run explicitly rejected; **PENDING DEVICE** |
| Permission enforcement | **Fully implemented (source verified)** | `requestLocalApproval` for sensitive operations; Phase 13 signal approval; no `always` auto-approval; **PENDING DEVICE** UI dialog |
| Permission state visibility | **Fully implemented** | new read-only `/perm/get` reports the single native mode and flags sensitive approval requirement |
| Approval audit | **Fully implemented** | `/audit/list` returns redacted action/decision/mode records from app-private storage; no path or credential logged |
| Workflow status | **Fully implemented** | `/workflow/status` maps real terminal sessions to the existing JS chips; no fake stages/URLs |
| No key/secret leakage in logs | **Fully implemented (source verified)** | fresh PTY env, redacted audit, bridge token only in header; live log capture **PENDING DEVICE** |
| CLI compatibility routes | **Fully implemented (source verified)** | `/opencode/run`, `/run/read`, `/run/cancel`, `/run/probe` preserved |

## 4. Remaining honest gaps

| Item | Classification | Reason |
| --- | --- | --- |
| Bundled Android Bash runtime | **Implemented but disconnected** | `AndroidBashRuntime.kt` has no build-time asset/task; `/system/bin/sh` is the honest fallback |
| `/perm/set` | **Missing (deliberate)** | Settings remain in the existing UI; no new visible control or headless setter added |
| Persistent agent memory, plugin marketplace, generic upstream FS/Git endpoints | **Not applicable on Android** | out-of-workspace storage, third-party code execution and workspace-jail bypass |
| AGY `/api/abort`, `/api/models`, `/api/quotas` | **Mocked upstream** | upstream stubs; CodeSpace does not treat them as real |
| App-level PTY/OpenCode/permission tests | **PENDING DEVICE** | no UI automation or APK install path in this sandbox |

## 5. Phase 14 closures made

- Real on-device bridge smoke evidence (startup, loopback, auth, relay/SSE route, shutdown).
- Terminal metadata persistence + safe stale-process reconciliation.
- Honest `/workflow/status`, read-only `/perm/get`, redacted `/audit/list`.
- Device-owned routing updated so new headless routes stay local when an Android workspace is active.
- GPL archive updated for all Phase 14 sources and reports.
