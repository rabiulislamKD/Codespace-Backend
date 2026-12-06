# Phase 21 — Device Checklist (manual, with ADB/UI access)

The sandbox used for Phase 21 can execute the CLI but cannot drive the CodeSpace APK UI. Complete these on the physical Infinix X6881 (Android 14, ARM64) with ADB and record real evidence. Do not mark any item PASS without it.

| # | Workflow | Status | Evidence to capture |
| --- | --- | --- | --- |
| 1 | Install Phase 21 APK | BLOCKED | `adb install -r`, `pm path com.codespace.android` |
| 2 | Launch app, select free model `opencode/hy4-flash-free` | BLOCKED | screenshot/model field |
| 3 | Send real chat message through CodeSpace | BLOCKED | session ID, streamed text, exit status |
| 4 | Verify response delivered to correct chat session | BLOCKED | two sessions with distinct tokens |
| 5 | Confirm no external API key used | BLOCKED | settings view + tool output |
| 6 | Confirm native auth used | BLOCKED | `opencode auth list` equivalent from app context |
| 7 | Stop mid-response, verify correct process terminated | BLOCKED | PID before/after, no orphan |
| 8 | Session isolation and reconnect | BLOCKED | event IDs, no duplicates |
| 9 | Paid-provider config regression | BLOCKED | saved key unchanged, config generated only when key present |
| 10 | Permission approval/denial for terminal/file/Git/browser/network | BLOCKED | dialogs + denied-action proof |
| 11 | App restart / stale process reconciliation | BLOCKED | stale PID report |
| 12 | No secrets in logs/reports | BLOCKED | redacted logcat excerpt |

CLI-level checks already completed in this sandbox (PASS): version v2, native auth detection, model listing with free models, real free-model inference via `opencode run --standalone --format json --model opencode/hy4-flash-free` with exit 0 and response `OK`.

These CLI results do **not** replace items 1–12.
