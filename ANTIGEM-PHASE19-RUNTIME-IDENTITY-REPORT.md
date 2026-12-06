# Phase 19 — Runtime Identity / Routing Validation

## 1. What Phase 18 changed (static verification)

`codespace-core-3.18.4/src-js/03-bridge-client.js`:

- `CS_DEVICE_WORKSPACE_EP` now covers `/codespace/install-location`, `/workflow/diagnostics`, `/tools/installed`, `/dev/*` and `/ext/package/inspect`.
- When `csAndroidWorkspaceActive()` is true and native `localFiles` capability is present, these endpoints route via `csNativeCall`, the same adapter as `/info` and `/index/*`.

`MainActivity.kt` implements every routed endpoint natively:

- `/codespace/install-location` → `localInstallLocation()` (APK path, `installType: android-apk`)
- `/workflow/diagnostics` → `localWorkflowDiagnostics()`
- `/tools/installed` → `AndroidInstalledTools.list(localRoot)`
- `/dev/*` → `localDevEndpoint()` with honest Android Local responses
- `/ext/package/inspect` → native package inspection stub

This removes the mixed identity where `/info` came from the device but install location and dev endpoints came from Render.

## 2. Device execution status

The sandbox cannot drive CodeSpace chat or its WebView tool execution:

- no UI input (`INJECT_EVENTS` denied),
- no `uiautomator`,
- no screenshot,
- no APK install path,
- no adb.

Therefore an actual in-app `codespace_runtime_check` run could **not** be executed here. This is **BLOCKED**, not PASS.

## 3. Manual validation procedure (required)

On the installed Phase 18/19 app with an Android workspace open:

1. Run `codespace_runtime_check`.
2. Confirm:
   - `/info`: `platform: android`, `shell: /system/bin/sh`, Node `24.22.1`, Python `3.13`.
   - `/codespace/install-location`: install root under `/data/app/.../com.codespace.android-.../base.apk` or the app-private folder, **not** `/opt/render/project/src`.
   - launcher should be the APK path, **not** `/usr/bin/node`.
   - editable source should remain `not complete` unless the actual source folder was opened as workspace.
   - `/workflow/diagnostics` and `/tools/installed` should contain device-local data.
   - `/dev/*` endpoints should report Android Local capabilities.
3. If any endpoint still returns Render/backend paths, capture the full output and report it as a FAIL with reproduction evidence.

## 4. Classification

| Workflow | Status |
| --- | --- |
| Static routing fix present and correct | **PASS (source audit)** |
| In-app `codespace_runtime_check` identity agreement | **BLOCKED** |
| No Android-owned route returning Render info | **BLOCKED** (needs in-app run) |
