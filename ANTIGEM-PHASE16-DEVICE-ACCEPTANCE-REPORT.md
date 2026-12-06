# Phase 16 — Real-Device Acceptance Report

Date: 2026-11-25
Device: Infinix X6881, Android 14, `arm64-v8a` (observed with `getprop`).
Upstream pin: `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`.
Bridge SHA-256: `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`.
Bridge ELF: `7f454c46`, class 2 (ELF64), `e_machine=0xb7` (AArch64), 14,352,680 bytes.

## 1. Classification summary

| Status | Count |
| --- | --- |
| PASS | 3 |
| FAIL | 0 |
| BLOCKED | 12 |
| NOT TESTED | 6 |
| Total | 21 |

**PASS means executed successfully on the real device with observed evidence. BLOCKED and NOT TESTED are never counted as PASS.**

## 2. Device-executed PASS evidence

The pinned bridge binary was copied to an app-private temp folder, made executable, and run on this ARM64 device with `--bind 127.0.0.1`, a 12-character test token, a free loopback port and `--no-hub --no-claude --no-codex --no-opencode`.

Observed output (saved as `p16_bridge_evidence.txt`):

```text
health=200
status_unauth=401
status_auth=503
sse_unauth=401
sse_auth=503
shutdown=200
health_after=0
stopped_log=true
```

Interpretation:

- `health=200`: bridge started and served the unauthenticated health endpoint.
- `status_unauth=401`, `sse_unauth=401`: dynamic framed-header auth is enforced on relay and SSE routes.
- `status_auth=503`, `sse_auth=503`: authenticated requests reach the real OpenCode handler and receive an honest `disabled` response (OpenCode intentionally disabled for this smoke). This is not a model turn.
- `shutdown=200` and `health_after=0`: graceful shutdown worked and the loopback port was actually released.
- Log confirmed loopback bind and `antiGem Go server stopped`.

| # | Workflow | Status | Evidence |
| --- | --- | --- | --- |
| A3 | Dynamic authentication | **PASS** | 401 without framed header, 503 with `x-ag<token>_9qx` on a free loopback port |
| A4 (route portion) | Health/relay/SSE route + envelope auth | **PASS** | 200/401/503 results above on real device |
| A5 | Graceful shutdown and port release | **PASS** | shutdown 200, health refused afterward, stopped log |

## 3. BLOCKED workflows

| # | Workflow | Status | Exact blocker |
| --- | --- | --- | --- |
| A1 | Start CodeSpace and bridge via actual app lifecycle on `127.0.0.1:18764` | **BLOCKED** | `am start -n com.codespace.android/.MainActivity` is accepted but gives no UI evidence; `pm dump` denied; app-mediated start cannot be observed |
| A2 | Loopback bind specifically on `127.0.0.1:18764` | **BLOCKED** | `node net.Server.listen(18764,'127.0.0.1')` → `EADDRINUSE`; TCP connect succeeds but no HTTP response. Listener belongs to another UID/process not inspectable from this sandbox. Equivalent free-port bind passed, but this exact port could not be verified |
| C1 | Live approval/denial dialogs for terminal/filesystem/network/browser/Git | **BLOCKED** | `/system/bin/input` → `SecurityException: INJECT_EVENTS`; no UI automation from this UID |
| C2 | No silent approval / no permission-mode escalation in live app | **BLOCKED** | Requires UI + live app; only static audits available |
| C3 | Live secret/env exposure scan during a model turn | **BLOCKED** | No model turn and no accessible logcat from this UID |
| D1 | Real PTY input/output, ANSI, resize, process metadata | **BLOCKED** | Requires APK install + UI/input; source and self-test exist but cannot be executed here |
| D2 | CTRL+C/SIGINT/SIGTERM/SIGKILL and orphan-free termination through app | **BLOCKED** | Requires app terminal + process observation across app UID |
| D3 | Terminal output association with correct session | **BLOCKED** | Requires two live app sessions |
| E2 | App background/foreground output continuity | **BLOCKED** | Requires UI lifecycle control |
| E3 | App restart and stale-process reconciliation | **BLOCKED** | Requires installing/running the Phase 16 APK and real restart |
| F1 | SAF folder selection, read/write, permission denial | **BLOCKED** | Requires SAF picker UI and document URI grant |
| F2 | Workspace path redirection check | **BLOCKED** | Requires SAF/app workspace UI |

## 4. NOT TESTED workflows

| # | Workflow | Status | Reason |
| --- | --- | --- | --- |
| B1 | Start an actual OpenCode session from CodeSpace chat | **NOT TESTED** | No accessible app UI/provider login |
| B2 | Real user message with correct provider/model | **NOT TESTED** | No live provider/model turn available |
| B3 | Real streaming assistant output in the correct chat | **NOT TESTED** | Requires live SSE payload from a real turn |
| B4 | Multiple OpenCode sessions with no cross-talk | **NOT TESTED** | Requires live app + provider |
| D4 | Live SSE reconnect / duplicate suppression / resume | **NOT TESTED** | Route auth verified; payload stream and reconnect not exercised |
| D5 | Stop during a live AI response | **NOT TESTED** | Requires live model turn |

## 5. FAIL workflows

No workflow was executed and failed. **FAIL count: 0.**

## 6. Defects found and repaired

No genuine product defect was reproduced from this environment. The `18764` condition is an environment blocker (port already held by an inaccessible listener), not a CodeSpace code defect, so no code was changed for it. Release metadata and regression assertions were updated for Phase 16 only.

## 7. Final acceptance statement

The project is **not fully device-validated**. Only bridge-level workflows on a free loopback port passed on the physical device. All app-level workflows remain BLOCKED or NOT TESTED and are specified in `ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md`.
