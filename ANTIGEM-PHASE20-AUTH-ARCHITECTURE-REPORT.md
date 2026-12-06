# Phase 20 — Authentication Architecture Audit

## 1. Components inspected

| Component | Actual behavior | Problem before repair |
| --- | --- | --- |
| `AndroidOpenCodeRuntime.kt` launcher | Runs official `/data/data/com.termux/files/usr/bin/opencode` through a Termux login shell | Correct; no third-party CLI |
| `MainActivity.localOpenCodeRun()` | Generated `OPENCODE_CONFIG` and always set `env OPENCODE_CONFIG=...` | **Always replaced native OpenCode config**, so native login/providers could be ignored even with no saved external keys |
| `AndroidOpenCodeRuntime.status()` | `authenticated` derived only from saved CodeSpace key identifiers | **Incorrectly reported no auth for native-only users** |
| `19-activitybar-composer.js` runtime gate | Android/Termux runtime OK enables CLI regardless of keys/models | Already correct; no mandatory API-key gate for execution |
| `formatProviderError()` auth guidance | Told user to check API key for all auth errors | Misleading for native-login providers |
| Bridge auth (framed header) | Independent loopback token auth | Preserved; unrelated to provider auth |

## 2. Repairs made

1. **No generated config when no external keys.** `localOpenCodeRun()` now omits `OPENCODE_CONFIG` entirely unless at least one nonblank saved provider key exists. The selected model is still passed via `--model`, so model choice is preserved. Native `~/.config/opencode` and native auth files are no longer overwritten.
2. **Native auth detection.** `AndroidOpenCodeRuntime.nativeAuthState()` runs read-only `opencode auth list` via the existing Termux command path, counts entries and retains only non-secret source tokens (`environment`, `file`, etc.). No credential values are read, logged or returned.
3. **Accurate status states.** `authenticated` is now true when either a native session or an external key exists. `authenticationState` distinguishes `native-session`, `external-key`, `native-session-and-external-key` and `not-configured`.
4. **Correct auth error guidance.** 401/403 messages now mention official OpenCode native login as well as external API keys.

## 3. Preserved behavior

External provider keys remain supported and are injected only when saved. Paid-provider users keep their existing flow. No key is rotated, deleted or copied into logs. CLI routes, bridge auth, permissions, UI and pinned upstream unchanged.


## v51.3 superseding behavior update

The historical Phase 20 snapshot above predates the CodeSpace MCP gateway. In v51.3, `localOpenCodeRun()` always creates a narrow generated configuration overlay so OpenCode can reach the per-run CodeSpace MCP gateway. This overlay is not intended to replace native Termux configuration: OpenCode's config merge behavior is retained. Provider credentials are added under `providers` only for nonblank keys saved in CodeSpace. The MCP bearer token is passed only to the private standalone process environment and is never logged. Therefore, the old statement that `OPENCODE_CONFIG` is omitted entirely when there are no saved external keys is superseded; the intended invariant is that no external provider credentials are synthesized or injected unless saved by the user.
