# CodeSpace Android — Item 7 SAF MCP stdio workspace services (v51.20)

**Baseline:** CodeSpace v51.19 SAF SQLite source ZIP  
**Release identity:** `3.19.1-android-v51.20` / Android `versionCode 31890`  
**Scope:** Enable approval-gated MCP stdio servers for SAF-selected workspaces using the existing app-private SAF execution mirror.

## Audit findings

The existing `AndroidLocalMcp` already implemented MCP Streamable HTTP and stdio transports. Stdio launch was intentionally refused when a SAF workspace was selected. Removing that guard alone would have been unsafe: stdio servers are long-lived processes and can change their working directory after startup. A one-time mirror import would not export those changes reliably.

The update reuses the existing `AndroidLocalMcp` process manager, `MainActivity` MCP routes and `AndroidSafExecutionWorkspace` SHA-256 import/export lifecycle. No duplicate MCP client or new runtime dependency was added.

## Changes

- SAF MCP stdio launch imports the selected tree before starting the process.
- SAF mode accepts executable `.sh`, `.run`, and `.command` launchers from `.codespace-tools/bin`. SAF providers do not preserve portable executable mode bits; the existing mirror restores executable permission for these conventional script extensions. Other launcher types remain rejected in SAF mode.
- Executables are still resolved under `.codespace-tools/bin` and started directly with `ProcessBuilder`; no shell command string is constructed. Working directories remain confined to the active workspace mirror.
- Each server session captures its original SAF tree URI and workspace identity. Tool calls are refused if the user switches to another workspace; final exports cannot be redirected to a newly selected folder.
- Before each approved MCP tool call, the selected SAF tree is imported. After the tool returns, mirror changes are exported through the existing compare-before-write SHA-256 policy. An export conflict is surfaced as a failure and the mirror copy is preserved.
- Explicit disconnect and process exit attempt a final export. If export fails, the stopped session remains visible as disconnected and `mcp_disconnect` can retry the export. Startup/disconnect errors include the session ID when a retry is needed.
- A process that closes stdout unexpectedly is stopped before the final export is attempted. If the direct child cannot be stopped, the app refuses to report a successful disconnect or export.
- While a SAF MCP stdio session owns its mirror, other workspace execution is blocked. This prevents a terminal, package manager, or build task from concurrently importing/exporting the same mirror.
- SAF sync-out now checks that each local file remains stable across the snapshot read. A file changing during the read is refused for that export attempt instead of sending a potentially torn snapshot.
- Agent tool descriptions and feature-status documentation now explain the SAF launcher limits, synchronization behavior, deletion limitation and app-UID security boundary.

## Explicit limitations

- **Not an OS sandbox:** MCP servers execute with the CodeSpace Android app UID and its permissions. Only use trusted servers. The implementation stops the direct process but is not a hardened process-group sandbox for arbitrary detached descendants.
- **Deletion semantics:** The existing SAF mirror deliberately does not propagate local deletions. MCP tools can create or edit files and those changes can sync; deleting a file in the mirror does not automatically delete its SAF counterpart.
- **Launcher types:** SAF stdio currently accepts only `.sh`, `.run`, and `.command` executable launchers. App-private Local stdio retains its existing executable policy.
- **Crash boundary:** A normal process exit, explicit disconnect, and Activity teardown attempt final export. Abrupt OS process death can prevent callbacks from completing. Mirror changes remain private and are subject to the existing conflict checks on the next synchronization.
- **Remaining Item 7 work:** SAF Git fetch/pull/push, SSH remotes and linked worktrees remain unsupported. SAF language servers remain restricted. This update does not claim Item 7 is fully complete.

## Independent second review

A separate review checked:

1. Direct executable path confinement and no shell-string invocation.
2. Workspace identity pinning, workspace-switch refusal and single-mirror execution ownership.
3. Sync-in before tool execution and compare-before-write sync-out afterward.
4. Stable file snapshot detection, conflict preservation and explicit retry after failed final export.
5. Direct-child termination before final sync, disconnected-session visibility and Activity teardown behavior.
6. Existing approval prompts and the documented same-app-UID—not OS-sandbox—security boundary.

No duplicate MCP transport, duplicate workspace abstraction, or new dependency was introduced.

## Verification

| Verification | Result |
|---|---:|
| Root `verify-*.cjs` scripts | **53/53 passed** |
| New `verify-android-saf-mcp-stdio.cjs` | **24/24 passed** (included in the root total) |
| Android Local services verifier | **26/26 passed** |
| SAF execution verifier | **41/41 passed** |
| SAF workspace verifier | **24/24 passed** |
| SAF SQLite verifier | **17/17 passed** |
| Focused Node regression files | **34 passed, 0 failed** |
| `AndroidLocalMcp.kt` standalone Kotlin compile with minimal JSON/network stubs | Passed |
| JavaScript syntax checks | Passed |
| ZIP integrity | Passed |

The 34 focused Node tests were from the SAF export-recovery, SAF safety, browser-bundle synchronization and LSP workspace-edit integration test files. The broader Node test suite did not finish within the four-minute run limit; it was stopped after 31 reported subtests, so no full-suite pass is claimed.

## Validation not performed

- No Android Gradle/Kotlin application build: the Android SDK and Gradle executable were unavailable.
- No APK was built.
- No emulator or physical-device test was performed.
- No live MCP stdio server was launched against an actual SAF provider. The Android process lifecycle, launcher permissions, SAF provider writes, conflict recovery and app background/termination behavior still require device acceptance testing.

This is a **source-level update**, not a device-certified release.
