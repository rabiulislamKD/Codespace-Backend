# Phase 15 — Manual Acceptance Checklist (physical device with ADB)

This checklist is the executable acceptance procedure for everything that could **not** be driven from the Phase 15 development sandbox. It must be run by a tester with `adb` access on a physical ARM64 Android device. Mark each item PASS/FAIL with actual log/screenshot evidence. Do not mark a skipped item as passed.

## 0. Environment and install

- [ ] `adb getprop ro.product.cpu.abi` → `arm64-v8a`.
- [ ] `adb install -r CodeSpace-AntiGem-Phase15.apk` succeeds.
- [ ] `adb shell pm path com.codespace.android` returns the installed APK.
- [ ] Launch: `adb shell am start -n com.codespace.android/.MainActivity`.
- [ ] App reaches the normal CodeSpace UI; no startup crash dialog.
- [ ] Set a small app-private Local workspace folder for the tests below.

## 1. Headless self-test (real app code, no UI automation)

From an adb shell with the app in debug build and permission mode temporarily set to `all` via the existing UI:

```sh
adb shell am start -n com.codespace.android/.MainActivity
# Call the native adapter through the app WebView console or an instrumentation test:
# CodeSpaceNative.localApiCall('/dev/phase15-selftest', {})
```

- [ ] `ok:true`, `skipped:0` when permission mode is `all`.
- [ ] `secret_env_rejected.data.rejected:true`.
- [ ] `terminal_real_operations.data.outputSeen:true` (real PTY echo `P15_OK`).
- [ ] `terminal_real_operations.data.resized:true` and metadata contains `session_id`, `cols`, `rows`.
- [ ] `multiple_sessions.data.visible:2`.
- [ ] `background_cancellation.data.exited:true` with a non-null `code`.
- [ ] `stale_process_reconciliation.data.scanned:0` after clean stops.
- [ ] With permission mode `smart/ask`, the same call returns `skipped:2` and **never** reports privileged steps as passed.

## 2. App-level terminal

- [ ] Create terminal; xterm renders prompt; ANSI colors display.
- [ ] Type `echo hello`; live output appears before command exits.
- [ ] `pwd` equals the selected workspace folder.
- [ ] `cd subdir && pwd` changes only that session.
- [ ] Start two terminals; commands in one do not appear in the other.
- [ ] `sleep 30 &` then `jobs`; background job is tracked.
- [ ] `CTRL+C` interrupts foreground command and process is gone (`ps -A | grep sleep` from Termux or app log).
- [ ] `/term/kill` with SIGTERM and SIGKILL terminate the correct PID.
- [ ] Resize by rotating device / showing keyboard; `cols`/`rows` update.
- [ ] Run `node -e "process.exit(7)"`; exit code 7 is shown.
- [ ] Close terminal; no orphan process remains.
- [ ] Background app during a command; return and confirm output continuity.

## 3. OpenCode agent tool integration

- [ ] Configure a real provider/key in CodeSpace (do not log it).
- [ ] Send: `Run echo AGENT_P15_OK in the terminal and report the exact output`.
- [ ] Confirm OpenCode session created with a real `sessionId` and engine `antigem-opencode-bridge`.
- [ ] Confirm permission dialog appears for terminal/command execution.
- [ ] Deny once: no command executes; agent receives a denial error.
- [ ] Approve: real output `AGENT_P15_OK` returns to the same session.
- [ ] Ask agent to cancel a `sleep 60`; confirm process actually terminates.
- [ ] Start two concurrent agent sessions with different tokens; outputs do not cross.
- [ ] Interrupt SSE mid-stream; reconnect with `since`; no duplicate message IDs.

## 4. Permissions and security

- [ ] Terminal start, write, signal, file write, Git operation, browser action and network request each show exactly one approval dialog in `smart/ask` mode.
- [ ] Denial prevents execution (verify no process/file change).
- [ ] `/audit/list` shows redacted decisions; no command/path/token appears.
- [ ] `logcat` during a full turn contains no API key or `API_KEY` value.
- [ ] Termux RUN_COMMAND prompt appears for bridge start; bridge binds `127.0.0.1` only.
- [ ] SAF workspace: file read/write works; terminal execution is explicitly rejected; workspace never silently switches.

## 5. Streaming / restart

- [ ] Assistant text streams incrementally.
- [ ] Tool-call start/result/error events render with upstream-compatible envelope.
- [ ] Bridge restart while app is open: SSE reconnects and resumes without duplicate events.
- [ ] App restart with a live background command: Phase 14 reconciliation reports the stale PID and stops it only if cwd/cmdline match.

## 6. Evidence to attach

- `adb shell getprop ro.product.cpu.abi`
- `adb logcat -d | grep -E 'OPENCODE_EXEC_V44|Phase 15|phase15'`
- `/dev/phase15-selftest` JSON (redacted)
- Session IDs, tool-call IDs, real exit codes
- Screenshots that do not expose credentials
