# AntiGem × CodeSpace Phase 14 — Implementation Report

## 1. Starting point

Phase 14 was created from `CodeSpace-AntiGem-Phase13-Full-Source.zip` at `/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase14`. All Phase 11/12/13 work was preserved. Upstream HEAD and the pinned bridge binary were verified before and after changes.

## 2. Device environment inspection

The development shell runs on a physical Infinix X6881, `arm64-v8a`, Android 14 (SDK 34), as an untrusted app UID. `pm path` works for the host app, but `adb` and `input` are unavailable, and no CodeSpace APK install path exists from this sandbox. Therefore app UI/PTY interaction cannot be driven here; this is documented rather than claimed.

The pinned bridge binary itself **was** executed on the device, producing real evidence for startup, loopback binding, dynamic auth, relay/SSE route auth behavior and graceful shutdown.

## 3. Repairs and closures

### 3.1 Terminal reliability and stale-process recovery (existing implementation extended)

- `MainActivity.kt` Phase 14 support:
  - `phase14TerminalRemember(session)` writes real session metadata (id, pid, cwd, shell, command, startedAt) to app-private `filesDir/phase14/terminals.json`, capped at 40 records.
  - `phase14TerminalForget(id)` removes records on clean exit/stop.
  - `phase14ReconcileTerminals()` runs at app startup and via `/term/reconcile`. A leftover PID is signalled only when `/proc/<pid>/cwd` matches the recorded cwd **and** `/proc/<pid>/cmdline` contains the recorded shell. This prevents killing an unrelated reused PID. Metadata is then cleared; PTY fds are not reattached because they cannot survive process death.
- No new PTY engine, no tmux dependency, no process-restart illusion.

### 3.2 Honest status and permission visibility

- `/workflow/status` maps real terminal sessions to the fields the existing JS dashboard already renders (`id`, `name`, `running`, `status`, `exitCode`, `cwd`, `result`). No fake workflow stages or dev-server URLs.
- `/perm/get` reports the single native permission mode from the existing preference and states that sensitive operations still require approval. `/perm/set` was deliberately **not** added: settings remain in the existing UI.
- `/audit/list` exposes a capped app-private audit log of approval decisions. Records contain only timestamp, action category (≤120 chars), decision and mode — never the path, command, token or credential.
- `requestLocalApproval()` now records every path: main-thread denial, auto-allow modes, user allow, user deny/timeout.

### 3.3 Routing

- `03-bridge-client.js` device-owned endpoint regex now includes `/term/signal|cancel|info|reconcile`, `/workflow/status`, `/perm/get`, `/audit/list` so these existing native routes are not accidentally sent to a remote server when an Android folder is active.
- No OpenCode API relay schema was changed; CLI routes remain `/opencode/run`, `/run/read`, `/run/cancel`, `/run/probe`.

### 3.4 Packaging / GPL

- `app/build.gradle`: GPL archive renamed to `CodeSpace-AntiGem-Phase14-GPL-source.zip`; added `03-bridge-client.js`, `MainActivity.kt`, `NativePty.kt`, `native-pty.cpp`, `17-terminal.js`, all Phase 13 files and all five Phase 14 reports. Bridge hash verification unchanged.

## 4. What was deliberately not changed

- UI assets, controls, panels, settings and voice features.
- Bridge binary/source, OpenCode event schemas, providers, credentials, CLI fallback.
- Phase 12 engine, snapshots/history and Phase 13 signal/env/metadata endpoints.
- No new dependency, no remote fallback, no automatic approvals, no fake tool declarations.

## 5. Honest limitations

- App-level PTY interaction, permission dialogs, live SSE/model turns, SAF document behavior, multi-session isolation and OpenCode terminal tool calls remain **PENDING DEVICE** because the sandbox cannot install/drive the APK.
- Upstream terminal MCP server, tmux/SSH terminals, persistent agent memory, plugin marketplace and generic upstream FS/Git endpoints are not integrated; see the parity matrix.
- Bundled Android Bash runtime remains disconnected from the Gradle asset pipeline; `/system/bin/sh` is the honest fallback.
