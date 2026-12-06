# AntiGem × CodeSpace Phase 13 — Complete Capability Parity Matrix

Baseline: Phase 12 working tree (itself derived from the Phase 11 full source). Upstream pin verified with `git -c safe.directory='*' -C …/antigem-upstream rev-parse HEAD` → `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`. Bridge binary SHA-256 verified by Gradle → `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`.

Status labels: **Fully implemented**, **Partially implemented**, **Missing**, **Mocked/simulated**, **Implemented but disconnected**, **Implemented but failing**, **Not applicable on Android**. Device-dependent items are explicitly marked **PENDING DEVICE** even when source and build audit pass.

## 1. Terminal and PTY parity (highest priority)

| Capability | Actual upstream implementation | Actual CodeSpace implementation (after Phase 13) | Status | Missing behavior / repair |
| --- | --- | --- | --- | --- |
| PTY creation + lifecycle | `LocalTerminalManager.kt` `LocalPtySession`; Termux `TerminalSession`; `forkpty` child with `PR_SET_PDEATHSIG` | `app/src/main/cpp/native-pty.cpp` `NativePty_startWithEnv` + `MainActivity.localTerminalStart`; real bionic `forkpty`, session-leader child, fd/pid tracked | **Fully implemented** | None at source level. PENDING DEVICE for interactive shell behavior. |
| Interactive input/output | `LocalPtySession.write/writeCodePoint/writeBytes`; `TerminalView` key handling | `17-terminal.js` xterm `onData` → `/term/write` → `NativePty.write`; `termPoll`/SSE for output | **Fully implemented** | PENDING DEVICE for real keystrokes/ANSI rendering. |
| Live output streaming | upstream terminal MCP is **polling** (`terminal_read_output`); bridge GET/SSE on MCP returns 405 | Android Local polls `/term/read` every 700 ms; remote routes use SSE | **Fully implemented (parity with upstream polling)** | Do not add invented terminal SSE; upstream has none. |
| ANSI/control sequences | `TerminalRenderer`, `ANSI_ESCAPE_REGEX`, alt-screen/mouse sync | xterm.js renderer; native PTY sets `TERM=xterm-256color`, `COLORTERM=truecolor`; JS `stripAnsi` for plain view | **Fully implemented** | PENDING DEVICE for full-screen programs. |
| Persistent terminal sessions | tmux control mode, `probeRemoteTmuxWindows`, SharedPreferences restore | `nativeTerminals` in-memory map; cleanup on `onDestroy` | **Partially implemented** | No restore across Android process death. Deliberate: no tmux/server in CodeSpace; documented as PENDING DEVICE and not claimed. |
| Multiple sessions | `LocalTerminalManager.sessions`, tabs, remote tmux windows | `ConcurrentHashMap`, 8-active cap, tabs in `17-terminal.js` | **Fully implemented** | PENDING DEVICE for concurrent interactive sessions. |
| Working-directory management | `workingDirectory`, `ANTIGEM_INFO` pane path, SSH `cd` | `safeFile()` jail inside active workspace; `/term/start` and `/run` accept `cwd`; non-directory rejected | **Fully implemented** | SAF workspaces remain file-API only (documented platform restriction). |
| Environment variables | explicit env map (`PATH`, `HOME`, `TERM`, `COLUMNS`, …) | Phase 13 adds validated `env` to `/term/start` and `/run`; native builds a **fresh** env and never copies the app process environment | **Fully implemented** | Sensitive key names rejected; values capped. PENDING DEVICE for shell visibility. |
| Foreground/background commands | `RunManager` with exit marker, wake lock | `/run` foreground with timeout; `background:true` returns live `terminalId` and output via `/term/read` | **Fully implemented** | PENDING DEVICE for wake-lock behavior (not claimed). |
| Process tracking | `sessionExecutions`, `runningChannels`, `DeviceShellService.running` | `NativeTerminalSession(pid/process)`, `nativeTerminals` map, reader threads | **Fully implemented** | No mapping of agent tool ID → OS PID; documented under tool lifecycle. |
| Cancellation / termination | Ctrl+C/CTRL+D, `Process.sendSignal`, `killTree`, OpenCode interrupt | Phase 13 `/term/signal` + `/term/cancel` + `/term/kill` (SIGINT/SIGTERM/SIGKILL/CTRL+C), `/term/stop`, OpenCode `POST /session/{sid}/interrupt` | **Fully implemented (source/build verified)** | PENDING DEVICE for orphan-free termination. |
| Exit codes / error reporting | `ToolCall.exitCode`, `TerminalExecutionRecord.exitCode`, SSH exit status | `decoded_status()` returns `128+signal`; PTY reader reaps and records code; `/term/info` exposes `exit_code`, `/term/list` exposes `exitCode` | **Fully implemented** | PENDING DEVICE for signal-specific codes. |
| Terminal resize | `updateSize()` → `TIOCSWINSZ`; SSH `refresh-client` | `NativePty.resize` via `TIOCSWINSZ`; xterm `onResize` → `/term/resize`; ResizeObserver refit | **Fully implemented** | PENDING DEVICE for IME keyboard animation. |
| Cleanup / recovery | `close()`, `closeAll()`, `forceKillAll()` | reader EOF reaps orphan; `trimNativeTerminals()`; `onDestroy` stops bridge/terminals | **Partially implemented** | No process-restart recovery; no new tmux runtime introduced. |
| Permission-controlled terminal | mini-app `mcp:terminal/*` grants; upstream device-ID auth | `requestLocalApproval()` for start, run, write, **signal**; `bApproved` for start/write; native bridge loopback + dynamic token | **Fully implemented** | No silent `always` approval added (intentional security choice). |
| Android process/filesystem restrictions | Termux prefix, Shizuku/root where available | app-UID only, SAF rejected for PTY/run, canonical workspace jail, W^X-safe bash via linker64 | **Fully implemented** | Documented limitation, not a defect. |
| Upstream terminal MCP server | `AndroidLocalBridgeServer` `/terminal` MCP with 6 tools | Not present; CodeSpace uses its own native APIs and OpenCode's own tools | **Implemented upstream / Missing in CodeSpace (deliberate)** | Adding a second MCP HTTP server would duplicate architecture and violate the pinned bridge rule. Phase 13 exposes equivalent signal/info/cancel behavior through existing `/term/*` routes instead. |

## 2. Agent tools, sessions and execution

| Capability | Actual upstream implementation | Actual CodeSpace implementation | Status | Missing behavior / repair |
| --- | --- | --- | --- | --- |
| File read / write / edit / search | `FileToolExecutor` (implemented but unwired), agent CLI tools, `grep_search` declarations | `/fs/list,read,write,search,stat,history,undo,redo`; Phase 12 verification re-reads real files | **Fully implemented (CodeSpace APIs)** | `FileToolExecutor` is not integrated; not needed because CodeSpace uses its own controlled APIs. |
| Project / workspace awareness | `IdeDaemonManager.activeProject`, `Conversation.workspaceUri`, checkpoints | `localProjectUnderstand()`, `/workspace/state`, `/phase12/context` | **Fully implemented** | No automatic repo-wide relevant-file selector (upstream does not have one either). |
| Shell / command execution | `RunManager`, SSH exec, `DeviceShellService`, local helpers | `/run`, `/term/start`, AndroidOpenCodeRuntime, Node/Python runtimes | **Fully implemented** | No silent cloud fallback. |
| Tool registration / discovery | `getMcpToolsList()` inline + per-server MCP tools; Go scanner tool declarations compiled into system prompt | `08-tools.js` declarations/dispatch; Go bridge tool prompt in pinned binary; OpenCode CLI tools executed by bridge | **Partially implemented** | Go declarations are prompt text, not Android-callable tools; not repaired because calling them would require a second MCP stack. Documented honestly. |
| OpenCode session management | `OpenCodeBridgeClient` + `OpenCodeChatBackend` CRUD, polling, SSE | Kotlin supervisor + `29-antigem-native.js`; workspace validation, SHA staging, fresh sessions | **Fully implemented (Phase 11 hardening)** | PENDING DEVICE for live provider turn. |
| Session events / SSE | `events()` with reconnect/backoff/resync | `/api/opencode/x/event`, generation guard, per-session dispatch/dedupe, `window.__csAntiGemEvent` | **Fully implemented** | PENDING DEVICE for live reconnect. |
| Real-time assistant output | `transcript.apply()` event reducer, 80 ms throttle | `29-antigem-native.js` event normalization → persisted messages | **Fully implemented** | PENDING DEVICE for live model turn. |
| Tool-call lifecycle / results | `ToolCall` model (RUNNING/SUCCESS/FAILED/TERMINATED, exitCode, durationMs) | Phase 11 result verification; Phase 12 verification from real command output | **Partially implemented** | No unified `ToolCall` UI model; no tool-ID→PID mapping. Phase 12 only accepts evidence-backed results. |
| Cancellation / error recovery | interrupt, watchdog, optimistic rollback | bounded interrupt, `provider.free-limit` handling, Phase 12 rollback | **Fully implemented (client-side)** | PENDING DEVICE for live interrupt acknowledgment. |
| Multi-agent coordination | subagent transcript rendering; upstream bridge has no generic task queue | Phase 12 five real OpenCode sessions with explicit artifact handoff | **Fully implemented for Phase 12 scope** | Upstream `invoke_subagent` is daemon-side and not exposed by the pinned bridge. |
| Context / conversation handling | `ChatSessionStore`, `GlobalContext`, `AgentMemory` | persisted session IDs + Phase 12 real project context | **Partially implemented** | Persistent agent memory deliberately not integrated (privacy/retention). |
| Permission checks | layered device-ID, mini-app grants, per-tool approvals | existing `approve()`/`requestLocalApproval`, permission modes, bridge auth | **Fully implemented** | `permission.asked` intentionally supports `once|reject`, not silent `always`. |
| Browser / network tools | 17 upstream browser MCP tools + REST | CodeSpace browser exists; no upstream browser MCP server integrated | **Partially implemented** | Not added: would duplicate an existing browser stack and expand privileged surface. |
| Git workflows | `GitApiClient` REST for status/commit/push/pull/stash | JGit-backed `/git/status,diff,stage,unstage,commit,checkout,reset,stash,log` | **Fully implemented (CodeSpace routes)** | No Git writes without existing approval; no new remote behavior. |
| Checkpoints / snapshots | `ProjectCheckpoints` before-turn | local history/undo/redo + Phase 12 app-private snapshots | **Partially implemented** | Upstream automatic per-turn checkpoints intentionally not integrated. |

## 3. Explicitly not applicable / not integrated

| Item | Classification | Reason |
| --- | --- | --- |
| Upstream generic `/api/fs/*`, `/api/git/*`, `/api/terminal/*` endpoints | **Implemented upstream / Missing in CodeSpace (deliberate)** | CodeSpace already has controlled native APIs; exposing upstream generic endpoints would bypass SAF/workspace jail. |
| Persistent memory (`~/.antigem*`) | **Not applicable on Android** | Stored outside workspace, retention/redaction concerns; Phase 11 decision retained. |
| Upstream plugin/skill marketplace execution | **Not applicable on Android** | Third-party code execution and bridge APIs absent; no new dependency introduced. |
| AGY `/api/abort` stub | **Mocked upstream** | Upstream declares it but it is a stub; CodeSpace must not treat it as real. |
| `/api/models`, `/api/quotas` stubs | **Mocked upstream** | Not used by CodeSpace; CodeSpace uses its own provider/config system. |
| `/workflow/status`, `/perm/get`, `/perm/set`, `/audit/list` on Android local | **Missing** | Existing JS handles their absence with honest errors; Phase 13 does not fabricate them. |
| Bundled Android Bash runtime | **Implemented but disconnected** | `AndroidBashRuntime.kt` verifies/installs the runtime, but `app/build.gradle` has no `prepareBashRuntime` task/assets. Android Local correctly falls back to `/system/bin/sh` and reports the limitation. |
| Physical-device live verification | **PENDING DEVICE** | No ARM64 Android device available; see `ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md`. |

## 4. Phase 13 repairs made

1. `NativePty.kt` / `native-pty.cpp`: `startWithEnv` builds a fresh child environment; no inherited `environ`; sensitive keys rejected in Kotlin.
2. `native-pty.cpp`: `signal()` sends SIGINT/SIGTERM/SIGKILL/CTRL+C to the PTY foreground process group without closing the session.
3. `MainActivity.kt`: `/term/signal`, `/term/cancel`, `/term/kill` (upstream-compatible), `/term/info` (upstream-compatible metadata); `/term/list` extended with `workingDirectory`, `lastCommand`, `isCommandRunning`, `exitCode`, `pid`, `cols`, `rows`, `env`; `/term/start` and `/run` accept validated `env`.
4. `17-terminal.js`: kill control uses `/term/signal` with `SIGTERM`, relying on the single native approval instead of adding a duplicate dialog. No new control or panel.
5. GPL archive: Phase 13 name and modified terminal sources/reports included; pinned bridge unchanged.

No new terminal process engine, no second MCP server, no new visible UI, no silent approvals, no credential rotation, no remote fallback.
