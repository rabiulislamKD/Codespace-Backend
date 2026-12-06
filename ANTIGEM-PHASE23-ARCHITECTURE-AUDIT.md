# Phase 23 — Execution Architecture Audit

## 1. Native dispatch

`MainActivity.localApiCall()` (`MainActivity.kt:2351-2719`) is the single native route table. JS calls it via `csNativeCall()` (`03-bridge-client.js:22-57`), preferring `localApiCallAsync` on a background executor. Relevant route groups: chat/OpenCode `2458-2492`, Python `2578-2594`, Node `2595-2646`, shell/PTY `2675-2686`, Git `2700-2715`.

## 2. End-to-end traces (verified from source)

- Chat send: `send()` `19:658` → `runOpenCodeChat()` `19:521` → `runOpenCodeAndroidLocal()` `19:473` → Phase 12 intent guard `19:476`, bridge `19:482`, CLI polling `19:268`.
- `run_command`: `execTool()` `09:1112` → `execBridge()` `09:120` → approve `07:411` → `/run` `09:283/289` → `MainActivity.localTerminalRun()` `4649`.
- Node/Python: WebView only calls `/run`; native `localTerminalRun()` redirects `node` → `localNodeRun()` `5253` and `.py` → `localPythonRun()` `5047`. The dedicated `/runtime/node/exec` and `/runtime/python/exec` routes were previously unreachable from the agent.
- Git: no agent-facing git tool existed; sidebar uses `/git/*` (`20-git-permissions.js`), agent was told to use shell.
- AntiGem bridge: `AndroidAntiGemOpenCodeBridge` is a **second** OpenCode stack (SSE + `/opencode/bridge/*`) alongside `AndroidOpenCodeRuntime` CLI runs.

## 3. Confirmed gaps (repaired or documented)

1. Hardcoded capability claims: `/info.ptyAvailable=true`, `supportsNpmInstall=false` while `toolInstallers=["npm","pypi"]`, Python/Node versions from constants without probes.
2. Duplicated detection: five Android-local predicates in JS; repeated Termux package/permission probes; two OpenCode status sources.
3. Node cwd gate mismatch: main activity accepted custom device-storage workspace (`localRoot`), `NodeRuntimeService` required only `filesDir/workspace`.
4. Result reporting discarded `result.text` on non-zero exit and hardcoded `engine:'opencode-cli'`.
5. Four-plus divergent env recipes; only PTY strips sensitive env names.
6. No startup reconciliation for OpenCode CLI runs, node service, LSP/MCP children or `/run` background processes (only PTY has one).

## 4. Phase 23 repairs (smallest safe changes)

- Added shared native `/runtime/capabilities` registry with real checks for all eight runtimes and `/process/status` for tracked processes.
- Fixed Node service cwd validation to accept the configured `workspace_dir` while preserving containment.
- Added real PTY library detection and accurate `supportsNpmRegistryInstall`.
- Exposed existing native routes to the agent via new tools: `runtime_capabilities`, `node_exec`, `python_exec`, `git_status`, `git_diff`.
- Made device-owned route list include runtime/process/git endpoints.
- Preserved non-zero result diagnostics and actual `engine`/`model` values in chat.
- Dynamic runtime text in system prompt and runtime check.

No terminal engine, bridge, permission system or UI was replaced.
