# Phase 23 — Process Lifecycle Report

## 1. Existing ownership

- Native PTY / `/run`: `NativeTerminalSession` map + PID markers; Phase 14 metadata reconciliation at startup; `onDestroy` stops all PTYs.
- Node.js Mobile: `NodeRuntimeService` owns a process group; status files and group kill exist; reconciliation is opportunistic.
- OpenCode CLI: `AndroidOpenCodeRuntime.Session` holds shell + CLI PIDs from the two-line marker; `killRun()` terminates the recorded process tree via Termux `RUN_COMMAND`.
- AntiGem bridge: PID file in Termux home; lazy token recovery; SSE subscriptions in memory.

## 2. Phase 23 addition

`/process/status` returns a consolidated real list from `localTerminalList()` and `localNodeTerminalList()` with `id`, `runtime`, `command`, `cwd`, `running` and `code`. It does not invent processes or modify them.

## 3. Documented gaps (not changed)

- OpenCode CLI sessions, `/run` background processes, Node service, LSP/MCP children and background tasks lack full startup reconciliation across app death.
- `phase14ReconcileTerminals()` is metadata-only and cannot reattach PTY fds.
- Stop targets are specific per engine; no cross-engine “stop everything” was added.

No new terminal/process engine was introduced.
