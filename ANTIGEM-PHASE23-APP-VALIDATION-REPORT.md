# Phase 23 — App-Level Validation

The sandbox cannot install/launch the built APK, inject UI events, dump UI or read cross-UID logs. Therefore **no app chat-path test was executed**.

| Workflow | Status | Reason |
| --- | --- | --- |
| User sends chat request via CodeSpace UI | **BLOCKED** | no UI automation |
| Agent calls runtime_capabilities in app | **BLOCKED** | no UI automation |
| Permission approval/denial in app | **BLOCKED** | no UI automation |
| Real output delivered to correct chat session | **BLOCKED** | no UI automation |
| Streaming updates and completion in app | **BLOCKED** | no UI automation |
| Stop/cancel in app | **BLOCKED** | no UI automation |
| Multi-session isolation in app | **BLOCKED** | no UI automation |
| Phase 21 native-auth free-model turn | **PASS (CLI) / BLOCKED (app)** | real CLI inference proven earlier; app UI not exercised |
| Node/Python/Git runtime selection in app | **BLOCKED** | no UI automation |

CLI/source checks are reported separately and are never substituted for these app-level results. Exact manual procedure: `ANTIGEM-PHASE23-DEVICE-CHECKLIST.md`.
