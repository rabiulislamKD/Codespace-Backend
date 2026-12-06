# OpenCode native model discovery fix — v31

## Finding

CodeSpace's chat execution already avoids setting `OPENCODE_CONFIG` when no external provider keys are saved. Model discovery did not: it always generated and injected a CodeSpace config, including when the saved key store was empty. That made the model-list command run under a different configuration from a normal Termux `opencode models` command.

## Change

`discoverOpenCodeModels()` now injects a generated config only when at least one non-empty external provider key exists. Otherwise, it invokes the Termux OpenCode binary without overriding `OPENCODE_CONFIG`, preserving Termux's native configuration and authentication. The optional `--standalone` behavior and fallback retry remain intact. Diagnostics record only whether an external config was used and the number of configured provider entries; they do not log credential values.

## Known-working model IDs supplied for comparison

- `opencode/hy4-flash-free`
- `opencode/big-pickle`

These IDs are not hardcoded into the model list or forced into requests. CodeSpace continues to discover the actual model list from the installed CLI and passes the user's selected model through `--model`.

## Verification limits

The source-level verification script checks the conditional config behavior. It does not prove that a live provider request succeeds or that the HTTP 429 quota response is resolved. No Android Gradle build, APK build, or device test is claimed.
