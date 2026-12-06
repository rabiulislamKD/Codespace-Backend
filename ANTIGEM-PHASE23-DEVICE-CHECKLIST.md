# Phase 23 — Device / UI Checklist (manual, ADB required)

Complete on the Infinix X6881 (Android 14, ARM64) with the Phase 23 APK installed. Record real evidence; do not mark BLOCKED/NOT TESTED as PASS.

| # | Workflow | Status | Evidence |
| --- | --- | --- | --- |
| 1 | Install Phase 23 APK | BLOCKED | `adb install -r`, `pm path com.codespace.android` |
| 2 | Send chat request and see runtime selected | BLOCKED | transcript + `/runtime/capabilities` output |
| 3 | Approve terminal command and see real output in chat | BLOCKED | dialog + session ID + stdout/exit |
| 4 | Deny command and verify no process starts | BLOCKED | process list before/after |
| 5 | Run Node script via `node_exec` tool | BLOCKED | exit code + stdout |
| 6 | Run Python inline/script via `python_exec` | BLOCKED | exit code + stdout |
| 7 | `git_status`/`git_diff` in a real repo | BLOCKED | JSON output |
| 8 | Cross-runtime file visibility | BLOCKED | same file read by shell/node/python |
| 9 | Streaming updates and completion | BLOCKED | incremental transcript rows |
| 10 | Stop/cancel correct process | BLOCKED | PID before/after |
| 11 | Two chat sessions isolation | BLOCKED | distinct session IDs and outputs |
| 12 | Phase 21 free-model native-auth turn | BLOCKED | real response in chat |
| 13 | SAF workspace file access + shell rejection | BLOCKED | dialog + error message |
| 14 | App restart reconciliation | BLOCKED | stale PID report |

Automated/source-level results are in `ANTIGEM-PHASE23-TEST-REPORT.md`.
