# CodeSpace v30 — OpenCode authentication-state diagnostic fix

## Finding

The Android OpenCode adapter invokes the canonical Termux CLI at `/data/data/com.termux/files/usr/bin/opencode`, using Termux's home and login-shell environment. This matches the executable path reported by the user in Termux. The adapter also avoids generating an alternate `OPENCODE_CONFIG` when no external provider keys are configured, preserving the CLI's native configuration/authentication.

A concrete diagnostic bug was found in `AndroidOpenCodeRuntime.nativeAuthState()`: it treated any non-empty output from `opencode auth list` as proof of authentication. The user's exact output, `No authenticated integrations`, is non-empty, so CodeSpace could incorrectly report the native OpenCode account as authenticated.

## Fix

- Only recognized authentication source entries (`environment`, `env`, `file`, `stored`, `keychain`) now count as detected integrations.
- Explicit no-integrations informational output is ignored.
- Entry count now reports recognized auth-source entries rather than all output lines.
- No credential values are read, logged, or returned.
- Existing Termux executable selection and native-config preservation remain unchanged.

## Verification

- `node verify-opencode-auth-state.cjs` — 7/7
- `node verify-android-terminal.cjs` — 19/19
- `node verify-android-git.cjs` — 25/25
- `node codespace-core-3.18.4/verify-bridge.cjs` — 89/89
- `node verify-android-saf-execution.cjs` — 41/41
- `node verify-android-workspace-search-behavior.cjs` — 10/10
- `node verify-android-workspace-search-bounds.cjs` — 15/15
- `node --check verify-opencode-auth-state.cjs` — passed

## Important limitation

This corrects a false-positive authentication status; it does not itself prove or fix the provider's HTTP 429 `provider.free-limit` response. The Android app already calls the same Termux OpenCode executable path reported by the user, so the next decisive diagnostic is to compare the exact working model ID in Termux with the model ID passed by CodeSpace, and inspect whether saved external provider keys cause a generated config to be injected. No live provider request, Kotlin/Gradle build, APK build, or device test was run.
