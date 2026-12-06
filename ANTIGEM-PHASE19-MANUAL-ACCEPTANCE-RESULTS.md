# Phase 19 — Manual Acceptance Results / Procedure

No human-driven app acceptance was performed in this sandbox. The table below is the **pending manual record**; nothing here is marked PASS without evidence.

| Workflow | Status | Evidence required from tester |
| --- | --- | --- |
| Install Phase 18/19 APK | BLOCKED | `adb install -r` output, `pm path com.codespace.android` |
| Launch app and verify startup | BLOCKED | screenshot or `am start` + visible UI confirmation |
| Bridge start from app on 18764 | BLOCKED | framed header from UI, health 200, relay/auth results |
| `codespace_runtime_check` identity agreement | BLOCKED | full tool output; install root must be APK path, not `/opt/render/project/src` |
| `run_tests` real execution | BLOCKED | approval prompt, exit code, real output |
| `run_tests` denial | BLOCKED | proof no process started |
| `get_diagnostics` / `lint_project` | BLOCKED | real output or honest no-script result |
| OpenCode session + real model turn | NOT TESTED | session ID, provider/model, streamed text |
| OpenCode terminal tool call | NOT TESTED | tool-call ID, real command output |
| Terminal PTY input/output/ANSI/resize | BLOCKED | live terminal evidence |
| CTRL+C/SIGTERM/SIGKILL and cleanup | BLOCKED | process list before/after |
| Multiple session isolation | NOT TESTED | two session IDs with distinct outputs |
| Permission approval/denial | BLOCKED | dialogs + denied-action proof |
| Browser/network/Git permission | BLOCKED | dialogs + denied-action proof |
| SSE reconnect / bridge restart | NOT TESTED | event IDs before/after, no duplicates |
| Stop during live response | NOT TESTED | interrupt evidence |
| App background/foreground | NOT TESTED | output continuity evidence |
| App restart stale reconciliation | NOT TESTED | stale PID report and cleanup |
| SAF folder selection/read/write | BLOCKED | document URI grant, file content |
| Workspace path redirection check | BLOCKED | path shown before/after |

## Tester instructions

1. Install and launch the APK on the Infinix X6881 (Android 14, ARM64).
2. Open an Android workspace folder.
3. Execute each workflow above once for approval and once for denial where applicable.
4. Attach real outputs (redact tokens/keys), session IDs, exit codes and screenshots that do not expose credentials.
5. Reclassify each item as PASS/FAIL/BLOCKED/NOT TESTED based only on captured evidence.
