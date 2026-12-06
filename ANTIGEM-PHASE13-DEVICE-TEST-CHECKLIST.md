# AntiGem × CodeSpace Phase 13 — Device Test Checklist

**Status: PENDING — no physical ARM64 Android device was available during Phase 13 development.**

Every item below must be executed on a real ARM64 Android device before the corresponding capability can be called device-verified. Passing VM tests, static audits and a successful offline Gradle build are **not** substitutes for these checks.

## 0. Device and build preconditions

- [ ] Device is ARM64 Android with Termux and the CodeSpace companion runtime installed.
- [ ] Install `CodeSpace-AntiGem-Phase13.apk` from `/sdcard/Download/` and launch it.
- [ ] Confirm the app reports bridge binary SHA-256 `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`.
- [ ] Select a real SAF workspace folder with a small test project (Node.js and shell scripts recommended).
- [ ] Confirm bridge binds only to loopback and the dynamic auth header is still required.

## 1. Terminal / PTY parity

- [ ] Open the existing terminal UI; create one PTY session and type `echo hello` interactively. Live output streams back without buffering until exit.
- [ ] Run `printf '\033[31mred\033[0m\n'`; ANSI color/control sequences render correctly.
- [ ] Start an interactive program (`node`, `python` REPL or `sh`) and drive it with real keystrokes.
- [ ] Open a second terminal session concurrently; confirm both sessions remain isolated and independently addressable.
- [ ] `cd` into a subdirectory in one session and confirm the other session's cwd is unchanged.
- [ ] Export `P13_TEST=abc` in a session and confirm it is visible only in that session.
- [ ] Run a long command and cancel it; confirm the foreground process group is terminated and no orphan remains (`ps` check).
- [ ] Start a background command (`sleep 30 &`) and confirm the session remains responsive and the job is tracked.
- [ ] Trigger a non-zero exit (`exit 7` / `false`) and confirm the real exit code and error text are reported.
- [ ] Resize the terminal (orientation change / keyboard show-hide) and confirm PTY window size updates.
- [ ] Background the app and return; confirm session recovery/reconnection streams missed output.
- [ ] Deny a terminal permission prompt and confirm no command executes.

## 2. OpenCode terminal tool calls

- [ ] Start the AntiGem bridge and an OpenCode session from CodeSpace.
- [ ] Ask the agent to run `echo agent-terminal-check` through its terminal/shell tool.
- [ ] Confirm the tool is actually registered in the bridge's tool list and the call reaches CodeSpace's terminal implementation, not a stub.
- [ ] Confirm the tool result returned to the agent contains real stdout, exit code and duration.
- [ ] Ask the agent to run a command that requires approval; deny it and confirm the agent receives a real denial error.
- [ ] Ask the agent to cancel a running terminal tool call and confirm process cleanup.
- [ ] Ask the agent to read/write/search a workspace file and confirm real content changes and permission enforcement.

## 3. Sessions, events and streaming

- [ ] Start two OpenCode sessions; confirm SSE events are isolated to the correct session.
- [ ] Stream a long assistant reply and confirm real-time text/tool events render as they arrive.
- [ ] Interrupt a session mid-turn and confirm cancellation propagates to native tools.
- [ ] Reconnect to an existing session after transient network loss and confirm event replay/resume behavior.
- [ ] Confirm tool-call lifecycle events (start, result, error, cancellation) are delivered with correct IDs.

## 4. Files, git and project awareness

- [ ] Open a project with a manifest; confirm project type/scripts are detected from real files.
- [ ] Ask the agent to edit one file; verify real diff and that user changes in unrelated dirty files are preserved.
- [ ] Ask the agent to search with a distinctive token and verify real match paths/lines.
- [ ] Run a git status/diff/tool call in a dirty repository; verify no staged/index changes are made without approval.
- [ ] Deny a file-write permission and verify the file is unchanged.

## 5. Phase 12 regression

- [ ] Type `Fix the failing test in <file>` in the existing composer; confirm plan approval dialog appears before any edit or snapshot.
- [ ] Deny the plan and confirm no files change.
- [ ] Approve and confirm five real OpenCode sessions are created with distinct session IDs.
- [ ] Confirm verification runs real project commands and real exit codes.
- [ ] Force a failing test and confirm one bounded correction in the same repair session, then rollback if still failing.
- [ ] Confirm rollback requires separate approval and restores exact pre-change content.

## 6. Security and compatibility

- [ ] Confirm no terminal, filesystem, network, browser or Git operation is silently auto-approved.
- [ ] Confirm API keys/provider credentials do not appear in terminal output, agent logs or diagnostics.
- [ ] Confirm CLI compatibility route (`/opencode/run`) still works for a normal non-repair chat.
- [ ] Confirm no remote/cloud fallback route is used while an Android folder workspace is active.
- [ ] Confirm browser/network tools respect the existing permission and loopback model.

## 7. Evidence to capture for each checked item

- Android version, device model and ABI (`adb shell getprop ro.product.cpu.abi`).
- APK SHA-256 and bridge SHA-256 from the device.
- `codespace-diagnostics.txt` excerpt with `[OPENCODE_EXEC_V44]` lifecycle lines (secrets redacted).
- Session IDs, tool-call IDs and real command exit codes.
- Screenshots only when they do not expose credentials or private project content.
