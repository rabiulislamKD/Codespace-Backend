# AntiGem × CodeSpace Phase 13 — Implementation Report

## 1. Starting point and method

Phase 13 started from a clean extraction of `CodeSpace-AntiGem-Phase12-Full-Source.zip` into `/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase13`. No Phase 12 file was overwritten or restarted; Phase 12's engine, routes, snapshots, history and composer routing remain intact.

Audits inspected real implementations, not documentation:

- pinned upstream git HEAD `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`;
- upstream `LocalTerminalManager.kt`, `LocalTerminalBridge.kt`, `TmuxControlParser.kt`, `AndroidLocalBridgeServer.kt`, `OpenCodeBridgeClient.kt`, `OpenCodeChatBackend.kt`, `Models.kt`, `BrowserMcp.kt`, `GitApiClient.kt`;
- Phase 13 Kotlin `MainActivity.kt`, `NativePty.kt`, `native-pty.cpp`, `AndroidAntiGemOpenCodeBridge.kt`;
- Phase 13 JS `17-terminal.js`, `19-activitybar-composer.js`, `29-antigem-native.js`, `30-antigem-phase12-engine.js`;
- pinned bridge Go sources under `third_party/antigem-opencode/` and the Phase 11 capability matrix.

## 2. What upstream actually does

The real upstream terminal is Android/Kotlin: `LocalPtySession` wraps a Termux `TerminalSession` created via `forkpty`/`execve`, with an explicit environment map (`HOME`, `PATH`, `TERM=xterm-256color`, `COLORTERM`, `COLUMNS`, `LINES`, …), process-group signals, resize, exit-code markers, tmux `-CC` control mode and session restore. Agents reach it through six MCP tools (`terminal_list_sessions`, `terminal_send_command`, `terminal_read_output`, `terminal_create_session`, `terminal_kill_process`, `terminal_close_session`) and four REST endpoints, all on a loopback-only bridge with `X-Device-Id` auth.

OpenCode tool execution upstream is performed by the external OpenCode CLI/daemon; the app renders and approves events. The Go scanner's tool declarations are compiled into a system prompt, not invoked as Kotlin functions. Browser MCP has 17 tools; AGY's `/api/abort`, `/api/models` and `/api/quotas` are stubs.

## 3. What CodeSpace already had

CodeSpace already has a genuine bionic `forkpty` implementation (`NativePty`), a native terminal map with reader threads, xterm UI tabs, workspace-jailed cwd, `/run` foreground/background execution, approval-gated writes and commands, a loopback-only pinned AntiGem bridge with dynamic auth, SSE event routing, CLI fallback and the Phase 12 autonomous repair engine. Upstream's terminal MCP server is therefore **not** reproduced: doing so would create a second terminal/HTTP architecture and bypass the existing permission model.

## 4. Phase 13 repairs (all in existing implementations)

### 4.1 Explicit, secret-safe environment handling

- `app/src/main/java/com/codespace/android/NativePty.kt`: `start()` now delegates to a new `startWithEnv(..., env)`; added `signal()`.
- `app/src/main/cpp/native-pty.cpp`: `NativePty_startWithEnv` builds a **fresh** environment vector instead of copying the app process `environ`; only validated `KEY=value` lines plus controlled `HOME`, `TMPDIR`, `PWD`, `TERM`, `COLORTERM`, `PATH` are passed to the child.
- `MainActivity.kt`: `terminalEnvEntries()`/`terminalEnvSpec()` allow at most 32 variables, validate names, reject names containing `KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL|AUTH|PASS|PRIVATE|COOKIE` and cap values at 4096 characters. `/term/start` and `/run` accept `env`; the session records only the allowed key list.

### 4.2 Signal-based process control

- `native-pty.cpp`: `NativePty_signal` maps `SIGINT`, `CTRL+C`, `SIGTERM` and `SIGKILL` to the PTY foreground process group, leaves the PTY master open and reaps briefly.
- `MainActivity.kt`: new `localTerminalSignal()` validates the session ID and signal, requires explicit approval, and works for both PTY and non-PTY processes. Routes: `/term/signal`, `/term/cancel` (SIGINT alias), `/term/kill` (SIGTERM alias, preserving the existing UI call).
- `17-terminal.js`: the unchanged kill button now calls `/term/signal` with `SIGTERM` via plain `bcall`, because the native endpoint already shows the single required approval dialog. No duplicate prompt, no new control.

### 4.3 Upstream-compatible session metadata

- `/term/info` returns `session_id`, `title`, `working_directory`, `last_command`, `is_running`, `started_at_ms`, `exit_code`, ANSI-stripped `output`, `next`, `pty`, `pid`, `shell`, `cols`, `rows`, `env`.
- `/term/list` rows now include `workingDirectory`, `lastCommand`, `isCommandRunning`, `exitCode`, `pid`, `cols`, `rows`, `env` in addition to the existing fields.

### 4.4 Lifecycle and exit codes preserved

Existing behavior was audited and kept: EOF reaps the child via `waitForExit(2000)`, stops orphaned groups, closes the master fd; `decoded_status()` reports `128+signal`; reader threads cap buffers and track `baseOffset`; 8-active-session cap; SAF workspaces rejected for PTY/run; `onDestroy` cleanup. No change was made to the bridge, providers, credentials, CLI routes or Phase 12 logic.

### 4.5 GPL and packaging

`app/build.gradle`: archive renamed to `CodeSpace-AntiGem-Phase13-GPL-source.zip`; archive now includes `NativePty.kt`, `native-pty.cpp`, `17-terminal.js`, `MainActivity.kt`, all Phase 12 integration files, the Phase 13 parity matrix, implementation/test reports and device checklist. The pinned bridge hash verification task is unchanged.

## 5. Explicitly not changed

- No UI redesign, new visible control, voice/microphone feature or layout edit.
- No duplicated terminal engine, PTY library, MCP server, agent tool registry or execution backend.
- No bridge binary/source rebuild; no new dependency; no credential rotation.
- No silent approval: `permission.asked` still supports only `once|reject`; new signal operations require their own dialog.
- No remote/cloud fallback; loopback-only bridge and dynamic auth preserved.
- No fake MCP declarations, fake tool results or simulated successes.

## 6. Known limitations and honest gaps

- Terminal sessions are in-memory and are not restored after Android process death; upstream restores remote tmux windows, which CodeSpace deliberately does not create.
- Upstream's terminal MCP server and its six tools are not registered in CodeSpace because the pinned bridge does not host them; equivalent native `/term/*` endpoints exist but are not exposed as agent-callable MCP tools. This is documented as **Implemented upstream / Missing in CodeSpace (deliberate)**.
- Go scanner tool declarations remain system-prompt text; no Android-side generic tool registration API exists.
- `/workflow/status`, `/perm/get|set` and `/audit/list` remain absent on Android local; JS reports their absence honestly rather than faking data.
- Bundled Android Bash runtime remains disconnected in the build; `/system/bin/sh` is the honest fallback.
- No physical ARM64 Android device was available: live PTY keystrokes, ANSI rendering, background/orphan behavior, resize via IME, live SSE/permission dialogs and live model turns are **pending**, not verified.
