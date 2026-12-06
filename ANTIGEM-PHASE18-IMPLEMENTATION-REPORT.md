# Phase 18 — Workspace/Session Routing and Android Dev-Tool Delegation

## 1. Root cause

`codespace_runtime_check` calls five endpoints. `/info` is in `CS_LOCAL_FILE_EP` and always routes to the native Android adapter, while `/codespace/install-location`, `/workflow/diagnostics` and `/tools/installed` were not in any device-owned pattern. In a remote sandbox with an Android workspace selected, those three went to the Render server, producing desktop paths (`/opt/render/project/src`, `/usr/bin/node`) and “Open a workspace first” from `/dev/*`, while `/info` and `/index/*` still came from the device. That exactly explains the mixed runtime identity.

## 2. Fixes

### 2.1 Device-owned workspace endpoints

Added `CS_DEVICE_WORKSPACE_EP` in `codespace-core-3.18.4/src-js/03-bridge-client.js` covering:

- `/codespace/install-location`
- `/workflow/diagnostics`
- `/tools/installed`
- `/dev/health`, `/dev/deps`, `/dev/tests`, `/dev/lint`, `/dev/diagnostics`, `/dev/format`, `/dev/unused`, `/dev/phase15-selftest`
- `/ext/package/inspect`

When `csAndroidWorkspaceActive()` is true and native capabilities are present, these now route through `csNativeCall`, the same adapter as `/info` and `/index/*`. All are already implemented natively in `MainActivity.kt`.

### 2.2 Android dev-tool terminal delegation

In `09-browser-bridge.js`, added `p18AndroidLocal()`, `p18Scripts()` and `p18RunDevCommand()`. On Android Local, `run_tests`, `get_diagnostics` and `lint_project` now:

- discover real `package.json` scripts via `/fs/read`;
- require explicit approval;
- execute the real command through `/run` with a bounded timeout;
- report actual exit code and real stdout/stderr.

If no matching script exists, they state plainly that nothing was executed rather than returning a fake success. Desktop behavior is unchanged.

## 3. Preserved behavior

UI unchanged; no new visible controls. Bridge binary, upstream pin, CLI routes, permissions, providers, credentials, Phase 12–17 work and GPL notices unchanged.
