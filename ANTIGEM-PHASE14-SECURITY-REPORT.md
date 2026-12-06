# AntiGem × CodeSpace Phase 14 — Security Report

## 1. Scope

This report covers only what was inspected or exercised in Phase 14. Device app-level behavior remains pending and is not claimed.

## 2. Credential and secret handling

- Pinned bridge SHA-256 verified before and after changes: `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`.
- Real on-device bridge smoke used a **test-only** 12-character token generated for the exercise. The framed header was `x-ag<test-token>_9qx`, matching upstream `pkg/security/security.go`. The token was never placed in a URL, source file, APK, report or checksum manifest. No user/API credential was used or rotated.
- Unauthenticated requests to `/api/opencode/status` and `/api/opencode/x/event` returned `401`; the framed header was required. This was observed on the physical device.
- Native PTY construction uses a fresh environment; it never copies the app process environment, preventing inherited provider keys from reaching an agent-visible shell. Phase 13 rejects environment keys containing `KEY|TOKEN|SECRET|PASSWORD|CREDENTIAL|AUTH|PASS|PRIVATE|COOKIE`.
- New approval audit records contain no path, command, token, header or value; only action category, decision, mode and timestamp. Cap: 200 records, app-private storage.

## 3. Permission enforcement

- `requestLocalApproval()` remains the single gate for sensitive native operations. Phase 14 adds redacted audit records without changing decisions.
- Phase 13 `/term/signal` still requires explicit approval; `@term/kill` uses it. No silent `always` approval was added.
- `/perm/get` is read-only. `/perm/set` was deliberately not added; settings stay in the existing UI.
- Terminal execution remains rejected for SAF workspaces; no silent switch to another workspace or remote sandbox.
- Device-owned route routing was extended so new terminal/status/audit endpoints stay local when an Android folder is active; this prevents accidental remote exposure of local session metadata.

## 4. Process and loopback safety

- Bridge was started with `--bind 127.0.0.1`; log confirmed loopback-only listen. No non-loopback interface was available to probe from this sandbox, so external exposure was not tested.
- Graceful shutdown via authenticated `POST /api/shutdown` returned `200`; a subsequent health request was refused, confirming the listener and process actually stopped.
- Phase 14 stale-process reconciliation signals a leftover PID only when both `/proc/<pid>/cwd` and `/proc/<pid>/cmdline` match the recorded session. This avoids killing unrelated processes after PID reuse.
- PTY EOF path reaps or stops the child process group and closes the master fd. Cancellation via `/term/signal` and `/term/stop` is preserved.

## 5. No silent remote execution or fake success

- No new socket/server, no cloud fallback, no new MCP server and no new provider configuration.
- No simulated agent/tool result is counted as evidence. The only real device evidence is the bridge binary smoke test recorded in `ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md`.
- Live OpenCode tool execution, live model turns and app permission dialogs are pending, not claimed.

## 6. Residual risks / pending verification

- Live log capture on a device is needed to confirm no key appears in real terminal output or bridge logs during a model turn.
- Real app restart is needed to confirm stale-process reconciliation with actual killed/live PIDs.
- Concurrent agent session isolation and permission-denial behavior require UI/CLI device harness.
