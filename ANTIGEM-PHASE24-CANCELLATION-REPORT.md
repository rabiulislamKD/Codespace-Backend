# Phase 24 — Cancellation Report

App-level Stop tests are **BLOCKED** (no UI automation). Source evidence:

- Single-button Send/Stop: `csPrimaryMode()` `07:277-303`; `csStopActiveRun()` `07:304-308` clears queue, aborts `ctrl`, denies open approval.
- CLI fallback cancel: `/opencode/run/cancel` at `19:328`, `csNativeCall` has 180 s timeout and read polls carry no AbortSignal — Stop can be delayed (documented).
- AntiGem bridge cancel: `POST /session/{sid}/interrupt` `29:299-307`, bounded confirmation `29:364`.
- Native PTY/shell cancel: `/term/signal` requires approval (`MainActivity.kt:4787-4789`); `NativePty.stopProcessGroup` verifies group ownership.
- Node cancel: `localNodeTerminalStop` writes `cancelled` and group-kills the Node runtime process.

Device verification must capture PID before/after Stop and confirm the UI returns to Send state, no stale process remains, and a subsequent message can be sent.
