# Phase 24 — Restart / Recovery Report

## 1. Repairs

- `phase14ReconcileTerminals()` no longer counts signalled sessions as stale and no longer deletes metadata when a stop fails; failed PIDs remain for retry and the result reports `ok:false`.
- OpenCode user turns are persisted immediately, so a restart mid-run does not lose the prompt.
- Queued messages retain their originating session across a restart/switch.

## 2. Existing behavior (source-verified)

- Startup reconciliation runs before UI load (`MainActivity.kt:169-170`), checks `/proc/<pid>/cwd` and `cmdline`, signals only matching groups via `NativePty.stopProcessGroup`, and deletes consumed metadata.
- SAF grants persist in Android's persisted URI permissions; `/workspace/state` restores `permissionOk` after app restart (`MainActivity.kt:5505-5512`).
- Browser tabs restore from `browser_tabs` prefs (`701-716`); approval audit persists in app-private `files/phase14/approval-audit.json`.
- `onDestroy()` stops PTYs/SSE/executors but does not stop the UWB bridge service or reconcile non-PTY processes (documented limitation).

## 3. Device tests

Completed-execution restart, active-process restart, stale PID cleanup, transcript/workspace persistence and no duplicate command replay are **BLOCKED** without UI/adb. See device record.
