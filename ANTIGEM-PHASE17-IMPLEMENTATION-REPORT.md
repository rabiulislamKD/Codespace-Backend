# Phase 17 — Runtime Report & Tool-Guidance Repairs

## 1. Scope

Phase 17 starts from the Phase 16 full source. It fixes three confirmed defects reported by `codespace_runtime_check`; no UI, bridge, permission or architecture change was made.

## 2. Fixes

### 2.1 `[object Object]` runtime versions

`MainActivity.kt:/info` returns structured `node` and `python` JSON objects. `codespace-core-3.18.4/src-js/09-browser-bridge.js` concatenated them directly into the `codespace_runtime_check` report, producing `[object Object]`. Added a `runtimeVersion()` helper that extracts `value.version`, handles strings/numbers/null and appends `(unavailable)` when `available === false`. The report now shows real values such as `Node 24.22.1` and `Python 3.13`.

Also added `authenticationState` and `authenticationNote` to the safe OpenCode status fields shown by the runtime check.

### 2.2 Nonexistent Git tool names in agent guidance

`codespace-core-3.18.4/src-js/08-tools.js` `AGENT_NOTE` told the model to call `git_status` and `git_diff`, which are not defined tools in `src-js`. Replaced those references with the real supported path: `run_command` with `git status` / `git diff`. No Git capability was added or removed.

### 2.3 Hardcoded `authenticated: null`

`AndroidOpenCodeRuntime.kt:status()` hardcoded `JSONObject.NULL` for `authenticated`. It now derives the value from the saved OpenCode auth keys already passed into `status()`:

- `authenticated`: `savedKeys.length() > 0`
- `authenticationState`: `saved-keys-present` or `no-saved-keys`
- `authenticationNote`: explicitly states this is derived from saved keys and is **not** live provider validation

This removes the misleading `null` without pretending a provider was contacted.

## 3. Preserved behavior

UI unchanged; no new controls. Bridge binary, pinned upstream, CLI routes, permission system, credentials, Phase 12/13/14/15/16 functionality and GPL notices unchanged. Only the modified Kotlin/JS sources, GPL archive identity and regression assertions changed.
