# AntiGem × CodeSpace Phase 14 — Device Test Report

Date: 2026-11-25

## 1. Actual device environment

| Property | Value | How observed |
| --- | --- | --- |
| CPU ABI | `arm64-v8a` | `getprop ro.product.cpu.abi` on the running device |
| Android release | 14 | `getprop ro.build.version.release` |
| SDK | 34 | `getprop ro.build.version.sdk` |
| Model | Infinix X6881 | `getprop ro.product.model` |
| Shell UID | `u0_a2089` (untrusted_app) | `id` |
| ADB | not available inside this sandbox | `command -v adb` |
| UI input injection | `input` command unavailable | `command -v input` |
| CodeSpace package install | not attempted from this sandbox; no signature/install permission path | `pm path com.tom.rv2ide` works only for the host app |

The development shell is executing on a **physical ARM64 Android 14 device**, but it is confined to one app's files and has no UI automation or APK installation capability. Therefore app-level PTY interaction, permission dialogs and SSE-driven chat cannot be driven from here.

## 2. Real device validation actually performed

### 2.1 Pinned bridge binary executes on this ARM64 device

The bundled bridge was copied to an app-private temp folder, made executable and invoked:

```
./bridge --help
```

Observed: the real Go binary printed its full flag help, including `--bind` with default `127.0.0.1`, `--token`, `--port`, `--no-hub`, `--no-opencode` and `--claude-bin`. SHA-256 of the binary matched the pinned `1729db4a…9014`.

### 2.2 Real loopback startup, dynamic auth and graceful shutdown

The bridge was started on this device with:

```
--no-hub --no-claude --no-codex --no-opencode -t <12-char-token> -p <ephemeral-port> --bind 127.0.0.1
```

Real HTTP results:

| Request | Result | Meaning |
| --- | --- | --- |
| `GET /api/health` (no auth) | `200` with `{"status":"ok",…}` | health route intentionally unauthenticated |
| `GET /api/opencode/status` (no auth) | `401` | dynamic framed-header auth enforced |
| `GET /api/opencode/status` with `x-ag<token>_9qx: true` | `503` with `disabled:true` | authenticated relay reached OpenCode handler, which honestly reported OpenCode disabled |
| `GET /api/opencode/x/event` (no auth) | `401` | upstream SSE relay route protected |
| `GET /api/opencode/x/event` with framed header + `Accept: text/event-stream` | `503` disabled | SSE route exists with upstream envelope behavior |
| `POST /api/shutdown` with framed header | `200` | graceful shutdown accepted |
| `GET /api/health` after shutdown | connection refused | process actually exited and released the loopback port |

Server log confirmed `running at http://127.0.0.1:<port>` and `antiGem Go server stopped`. The framed header was derived from the 12-character token exactly as in upstream `pkg/security/security.go` (`x-ag` + token + `_9qx`). The token was generated for this test and is not a user credential; no real API key was used or logged.

### 2.3 What this proves and what it does not

Proven on the physical device: ARM64 execution of the pinned bridge, loopback-only bind flag and observed loopback reachability, dynamic token header enforcement, upstream relay/SSE route presence, honest disabled-provider response, and graceful shutdown with real port release.

Not proven here: CodeSpace app UI behavior, native PTY keystrokes, ANSI rendering, multiple terminal tabs, permission dialogs, app restart recovery, live OpenCode CLI/model turn, or SAF document handling.

## 3. Pending app-level device tests

These require installing/launching the Phase 14 APK and driving the UI (or an adb/UIAutomator harness). They are **pending**, not skipped-as-passed:

- PTY startup, interactive input/output, long-running commands.
- Multiple simultaneous sessions, background jobs, cwd and env handling, secret rejection.
- CTRL+C/SIGINT/SIGTERM/SIGKILL, cancellation with verified process termination.
- Resize, ANSI colors, full-screen applications, exit codes and error output.
- App background/foreground recovery and app-restart stale-process reconciliation.
- Real OpenCode terminal tool discovery, execution, output routing, cancellation and session isolation.
- Live SSE streaming, reconnect, duplicate suppression and permission dialogs.
- App-private vs SAF workspace behavior and permission denial.
- No key leakage in logs or terminal output.

See `ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md` for the detailed step list. Phase 14 retains it and adds the stale-process and workflow checks from this report.
