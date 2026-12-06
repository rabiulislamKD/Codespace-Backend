# OpenCode Android Workspace Routing Fix — v43

Version: `3.19.0-android-v43` (versionCode 31846)
Build: `gradle assembleDebug`
Status: automated tests + Android build verified on the build host. **Physical-device verification is
pending** (this environment has no attached Android device; see "Device verification" below).

## Reported symptom

With an Android folder selected in CodeSpace and the OpenCode engine enabled, sending a message
failed with:

```
OpenCode CLI request failed: Open a workspace folder in My Chat Agent first.
```

The exact string `Open a workspace folder in My Chat Agent first.` is produced **only** by the remote
`agent-server.js` `/opencode/run` handler (line ~775) when the server-side `ROOT` is not set. The
Render/remote server has no Android folder, so the message proved the request was leaving the device.

## Root cause

There were two independent defects. Either one alone reproduces the exact error; both were fixed.

### 1. `bcall()` never routed the OpenCode *execution* endpoints to the native adapter (primary)

`codespace-core-3.18.4/src-js/03-bridge-client.js` declared `CS_ANDROID_NATIVE_EP = /^\/opencode\//`
but **never used it**. The only OpenCode routing rule was:

```js
const opencodeMeta = /^\/opencode\/(keys|auth|models|status|install|workspace)/.test(pathname);
```

That covers key/status/model/workspace metadata — but **not** `/opencode/run`, `/opencode/run/read`
or `/opencode/run/cancel`. So even when `runOpenCodeChat()` correctly chose the Android-local path and
called `runOpenCodeAndroidLocal()`, that function's `bcall('/opencode/run', …)` fell through to the
remote `L.bridgeUrl` and hit the Render server. The remote server has no Android folder and returned
the error above, which `runOpenCodeChat()` wrapped as
`OpenCode CLI request failed: <message>`.

### 2. Workspace detection reached the native state only through the `hasLocalWorkspace()` gate (secondary)

`refreshWorkspaceInfo()` read `/workspace/state` and `/info` through `bcall()`, and `bcall()` only
routed those two device endpoints to native when `window.CodeSpaceNative.hasLocalWorkspace()` was
true. A stale `B.info` / a false negative from that gate could therefore hide a selected Android
folder and push the run to the remote server.

## Fix

- **`03-bridge-client.js`**
  - New `CS_OPENCODE_RUN_EP = /^\/opencode\/(run|run\/read|run\/cancel)$/` and
    `csAndroidWorkspaceActive()`.
  - `bcall()` now routes the run endpoints to the native adapter whenever an Android folder is the
    active workspace (canonical signal first, `hasLocalWorkspace()` fallback). A genuine remote/desktop
    workspace (no Android folder) still uses the remote `/opencode/run`.
  - `/opencode/workspace/sync-in|sync-out` were already always-native via the metadata rule.
- **`19-activitybar-composer.js`**
  - New `ocLocalCall()` — the Android-local runner calls the native adapter **directly** (never
    `bcall()`), so a remote bridge URL can never redirect an Android-folder run. All four endpoints
    (`/opencode/run`, `/opencode/run/read`, `/opencode/run/cancel`, `/opencode/workspace/sync-out`)
    use this single adapter.
  - `refreshWorkspaceInfo()` now queries the native adapter directly for `/workspace/state` and
    `/info`. When a non-app-private Android folder is selected the device is authoritative and a
    stale remote `/info` is never consulted (or allowed to overwrite the Android identity).
  - `isAndroidFolderWorkspace()` treats the canonical native `kind` (`saf`/`device`/`app-private`) as
    definitive: a selected-but-unavailable (revoked) folder is still an Android workspace, so it
    produces a clear error instead of falling through to the remote server.
  - `runOpenCodeChat()` routes to `runOpenCodeAndroidLocal()` whenever an Android workspace is active
    (or Local mode) and never silently falls back to the remote server or OpenCode Zen.

## Diagnostics (`[OPENCODE_WORKSPACE_V43]`)

`ocWsLog()` logs the enumerated routing values and also pushes them to the native `/diag/log`
endpoint, so a device capture in `/sdcard/Download/codespace-diagnostics.txt` shows them (the WebView
console alone is not captured there). Fields logged:

- `L.bridgeUrl`
- `hasLocalWorkspace()`
- `/workspace/state` response (`activeWorkspaceState`)
- `/info` response (platform/root/fileProvider/safWorkspace)
- `isAndroidFolderWorkspace()`
- `nativeMode`
- the endpoint actually selected for execution

Filter a capture with: `grep OPENCODE_WORKSPACE_V43 codespace-diagnostics.txt`.

## Routing contract

| Active workspace | Local Termux runtime | Endpoint used |
| --- | --- | --- |
| Android folder (SAF or device storage) | available | native `/opencode/run` (device) |
| Android folder, permission revoked | — | clear error; **no** remote/Zen fallback |
| Remote / desktop workspace, no Android folder | — | remote `/opencode/run` |
| Android Local sandbox mode | available | native `/opencode/run` (device) |

An Android-folder task is never sent to the remote `agent-server.js`.

## Tests

New `codespace-core-3.18.4/tests/opencode-workspace-routing-v43.test.js` (9 tests) loads the real
`src-js` fragments and drives the real functions (`runOpenCodeChat`, `runOpenCodeAndroidLocalOnce`,
`bcall`, `refreshWorkspaceInfo`, `isAndroidFolderWorkspace`, `ocLocalCall`) — it asserts on the
execution branch and the endpoint actually reached, not on source-string presence:

1. Android SAF workspace + Termux OK + remote bridge → native `/opencode/run`.
2. Android device-storage workspace + Termux OK + remote bridge → native `/opencode/run`.
3. Remote bridge selected + Android workspace active → still local execution.
4. Stale remote `/info` cannot override valid native workspace state.
5. Revoked Android folder → clear error, no remote dispatch.
6. Genuine remote workspace (no native adapter) → remote `/opencode/run`.
7. Local run/read/cancel/sync-out all use the same native adapter.
8. `bcall` routes `/opencode/run` to native for an Android folder and to remote otherwise.
9. Diagnostics use the `[OPENCODE_WORKSPACE_V43]` prefix and reach the device log.

Full suite: **168/168 pass** (159 before + 9 new). Verify scripts: android-folder-bridge 28/28,
sandbox 74/74, server-hardening 31/31, 3.12.8 16/16, menubar 43/43.

## Device verification (to be performed on the physical device)

1. Install `CodeSpace-v43.apk`.
2. Open a project folder (SAF or device storage), enable the OpenCode engine.
3. Select the remote/Render sandbox (to reproduce the original condition) with the Android folder open.
4. Send a message. Expected: the run executes on the device via Termux (no
   "Open a workspace folder in My Chat Agent first.").
5. Capture diagnostics and confirm `[OPENCODE_WORKSPACE_V43]` lines show
   `isAndroidFolderWorkspace:true`, `nativeMode:true`, `endpoint:"android-local:/opencode/run"`.

Automated verification cannot substitute for step 4–5; this report does not claim device verification.
