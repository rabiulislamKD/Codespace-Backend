# CodeSpace v48 — OpenCode retry parser and diagnostic redaction

## Confirmed parser fix

OpenCode JSONL `type: "retry"` events may carry an `error` object describing a transient provider
transport failure. They are retry lifecycle notifications, not terminal failures. The Android
OpenCode parser now logs a sanitized retry-scheduled marker and continues polling. Only terminal
`type: "error"` / error-part events enter the provider-error cancellation path.

A regression test feeds the exact retry-with-error shape, then a successful text event and process exit.
It verifies the answer is returned and `/opencode/run/cancel` is never called. Existing terminal-error
tests continue to verify that real errors are reported and stopped.

## Diagnostic credential fix

`AndroidOpenCodeRuntime.redactDiagnosticSecrets()` sanitizes every diagnostic message before it reaches
logcat or the shared staging log. It redacts `CODESPACE_MCP_TOKEN`, Bearer values, API/access/refresh
token and authorization assignments (including JSON-style keys), and sensitive CLI arguments.
`redactLaunchCommand()` additionally hides the prompt after ` -- `. A compiled Kotlin harness ran four
representative redaction cases successfully.

The previously written device log is not retroactively scrubbed by this source change. Delete the old
`Download/.codespace-opencode/opencode-exec-v44.log` from the device and stop/restart CodeSpace so any
old in-memory MCP gateway token is no longer active. Do not share the old log without sanitizing it.

## MCP server mode contract

MCP-enabled chat intentionally uses `opencode run --standalone` because the per-run MCP URL, token,
and config overlay must reach that invocation. Model discovery remains on the shared native Termux
`opencode models` command. The v47 contract test and documentation were corrected to describe this
intentional split; no shared-server migration was attempted.

## Verification

- Focused Node regression group: 62/62 tests passed.
- Termux parity source checks: 31/31 passed.
- MCP gateway source-integrity checks: 25/25 passed.
- Kotlin diagnostic redaction harness: 4/4 passed.
- JavaScript source and generated bundle syntax checks: passed.
- Full Android Gradle/APK build: not available in this environment; there is no Gradle executable or
  wrapper, no Android SDK `android.jar`, and `local.properties` points to a Windows-only SDK path.
  This ZIP is updated source, not a built APK.
