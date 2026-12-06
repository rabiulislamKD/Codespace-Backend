# Phase 16 — Manual Test Checklist (ADB / human-driven)

Run on the Infinix X6881 (Android 14, ARM64) with a host ADB connection. Record PASS/FAIL with real evidence. Do not mark BLOCKED or NOT TESTED items as PASS.

## A. Bridge on required port 18764

1. `adb shell getprop ro.product.cpu.abi` → `arm64-v8a`.
2. Force-stop and launch CodeSpace:
   - `adb shell am force-stop com.codespace.android`
   - `adb shell am start -n com.codespace.android/.MainActivity`
3. From the app UI, start the AntiGem/OpenCode bridge.
4. `adb shell "curl -s http://127.0.0.1:18764/api/health"` → 200 JSON.
5. `adb shell "curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:18764/api/opencode/status"` → 401.
6. Obtain the framed header from the app's bridge status UI (`x-ag<token>_9qx`) and repeat step 5 with that header → not 401.
7. Confirm SSE route `GET /api/opencode/x/event` with `Accept: text/event-stream` is authenticated and streams events.
8. Stop bridge from the app; confirm port 18764 is refused. If `EADDRINUSE` occurs before start, identify and stop the owning process with the user's consent and repeat.

## B. Real AI session

9. Configure a real provider/key in CodeSpace (never log it).
10. Send a short coding question in the existing chat composer.
11. Confirm `sessionId`, engine `antigem-opencode-bridge`, correct provider/model, and incremental assistant text.
12. Open a second session and send a distinct token; confirm no cross-talk.
13. Stop mid-response and confirm the OpenCode `interrupt` endpoint was called and output stops.

## C. Permission security

14. Trigger terminal start/write/signal; confirm one approval dialog in `smart/ask`, deny once and verify no process starts.
15. Approve and verify the command executes.
16. Repeat denial/approval for file write, network fetch, browser action and Git operation.
17. Confirm no `always` escalation occurs without an explicit user choice.
18. Capture `logcat -d` during a full turn and scan for API keys and `API_KEY`; attach redacted excerpt.

## D. Terminal integration

19. Open terminal; run `echo HELLO` and confirm live xterm output.
20. Print ANSI color text and confirm color rendering.
21. Run `pwd`; confirm workspace path. Change directory in one session and verify isolation in another.
22. Start two terminals concurrently.
23. Run `sleep 60`, send CTRL+C, and verify the process is gone (`ps -A` from Termux or app diagnostics).
24. Send SIGTERM and SIGKILL via `/term/kill`; verify correct PID termination and exit codes.
25. Resize terminal by rotating device and by showing the keyboard; confirm `cols`/`rows` update.
26. Run a foreground failing command and confirm real exit code/error output.

## E. Streaming and recovery

27. Force-close the bridge while streaming; confirm SSE reconnects without duplicate events.
28. Background the app during a command/turn; return and verify output continuity.
29. Restart CodeSpace with a background command running; confirm Phase 14 reconciliation reports/stops stale PID only when cwd/cmdline match.
30. Confirm no orphan process is reported active.

## F. Storage access

31. Select a SAF folder; read and write a small file; verify content.
32. Deny URI permission and verify the app handles it without crashing.
33. Confirm terminal execution is explicitly rejected in SAF mode and workspace path is not silently redirected.

## Evidence to attach

- `adb shell getprop ro.product.cpu.abi`
- `adb shell pm path com.codespace.android`
- APK SHA-256 and bridge SHA-256
- Redacted `/dev/phase15-selftest` JSON if used
- Session IDs, tool-call IDs, exit codes
- `logcat` excerpts with credentials redacted
