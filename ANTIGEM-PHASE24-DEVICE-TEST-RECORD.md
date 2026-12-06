# Phase 24 — Device Test Record

Device: Infinix X6881 · Android 14 · arm64-v8a (observed via `getprop`).
Installed package: `com.codespace.android` (`pm path`). Packaged identity: `com.codespace.android`, versionCode `31857`, versionName `3.19.1-android-v47.7` (parsed from Phase 23 APK `AndroidManifest.xml`).
Limitation: no adb, no `INJECT_EVENTS`, no `uiautomator`, no screenshot capture from this sandbox. Real app UI tests could not be executed.

| ID | User request | Runtime expected | Permission | Status | Evidence |
| --- | --- | --- | --- | --- | --- |
| A | "Run pwd and tell me the current working directory." | Termux/native shell | approval per policy | **BLOCKED** | requires UI |
| B | "Run a Node.js script that prints the Node.js version and cwd." | Node.js Mobile | approval | **BLOCKED** | requires UI |
| C | "Run a Python script that prints version and calculates 125*8." | Chaquopy Python | approval | **BLOCKED** | requires UI |
| D | "Check Git status of current workspace without modifying files." | JGit | read-only | **BLOCKED** | requires UI |
| E | Harmless coding question via OpenCode route | official v2 CLI + native auth | approval events | **BLOCKED** | requires UI |
| P1 | Approve terminal command | native dialog | Allow | **BLOCKED** | requires UI |
| P2 | Deny file delete | native dialog | Deny | **BLOCKED** | requires UI |
| S1 | Incremental feed before completion | bridge/CLI feed | n/a | **BLOCKED** | requires UI |
| X1 | Stop running Termux command | native signal approval | approval | **BLOCKED** | requires UI |
| X2 | Stop OpenCode generation | interrupt | n/a | **BLOCKED** | requires UI |
| I1 | Two chat sessions isolation | per-session routing | n/a | **BLOCKED** | requires UI |
| F1 | SAF picker + file CRUD | SAF document APIs | approval | **BLOCKED** | requires UI |
| R1 | Restart with completed execution | transcript/workspace persistence | n/a | **BLOCKED** | requires UI |
| R2 | Restart with active process | Phase 14 reconciliation | n/a | **BLOCKED** | requires UI |

Status labels used: **PASS**, **FAIL**, **BLOCKED**, **NOT TESTED**, **NOT APPLICABLE**. Automated/source-level results: **PASS** — see `ANTIGEM-PHASE24-TEST-REPORT.md`. No app-level row is marked PASS or NOT TESTED as success. Manual steps are embedded in each report and the phase-23 device checklist structure.
