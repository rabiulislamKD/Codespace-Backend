# Phase 24 — Chat Execution Report

## 1. Test cases A–E (actual app UI)

All five require driving the installed CodeSpace UI. This sandbox cannot do so.

| Test | Request | Runtime expected | Status |
| --- | --- | --- | --- |
| A | "Run pwd and tell me the current working directory." | Termux / native shell | **BLOCKED** |
| B | "Run a Node.js script that prints the Node.js version and cwd." | Node.js Mobile via node_exec/run | **BLOCKED** |
| C | "Run a Python script that prints version and calculates 125*8." | Chaquopy Python via python_exec/run | **BLOCKED** |
| D | "Check Git status of the current workspace without modifying files." | JGit `/git/status` | **BLOCKED** |
| E | Harmless coding question through existing OpenCode route | official v2 CLI, native auth | **BLOCKED** (app UI) |

Phase 21 proved real CLI inference at the launcher level (`opencode run --standalone`, text `OK`); it is **not** an app-chat PASS.

## 2. Observable evidence prepared

- Transcript: `#chat .umsg`, `.amsg`, `.errmsg`; activity feed `#maActivityFeed .ma-feed-row`.
- Console/diagnostics: `[OPENCODE_EXEC_V44]` events, `[OPENCODE_SELECT_V42]`, `[OPENCODE_WORKSPACE_V43]`.
- Native audit: `/audit/list`, `/perm/get`, `/dev/phase15-selftest`.
- Runtime selection: `/runtime/capabilities`, `/process/status`.

Exact steps are in `ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md`.
