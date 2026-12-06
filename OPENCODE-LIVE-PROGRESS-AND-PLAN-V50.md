# OpenCode Live Progress & Plan — v50

## Scope

This update starts from the supplied CodeSpace `3.19.1-android-v49.0` source. It improves the Android-local OpenCode CLI activity display without changing the Termux launcher, model selection, authentication, MCP configuration, workspace routing, or adaptive polling cadence.

## Changes

- Parse OpenCode `step_start` and `step_finish` JSONL events into visible activity-feed rows.
- Track tool lifecycle rows by call/part ID and update the same row when a completion event is received.
- Display concise action labels for common file, shell, search, and todo tools; labels are based on observable tool input, not private model reasoning.
- Import a native `todowrite` / `todo_write` / `update_plan` payload into CodeSpace's existing task-plan panel when the event contains a recognizable `todos`, `steps`, or `items` array.
- Map native todo states into CodeSpace plan states (`pending`, `in_progress`, `completed`, `blocked`). No plan is fabricated if no todo payload is emitted.
- Show honest no-output waiting states after 2.5, 10, and 30 seconds while the CLI remains started and has not exited. This updates a progress row and does not increase polling frequency.
- Retry diagnostics now record `attempt`, `nextRetryAt`, retry delay derived from `nextRetryAt` when needed, provider error type, and status. Retry remains non-terminal.
- Record launch-to-first-CLI-output and launch-to-first-assistant-text timings in diagnostics to distinguish CLI startup/provider wait from later generation time.

## Files changed

- `codespace-core-3.18.4/src-js/19-activitybar-composer.js`
- `codespace-core-3.18.4/tests/opencode-jsonl-error-v46.test.js`
- `codespace-core-3.18.4/js/app.js` (generated desktop bundle)
- `app/src/main/assets/codespace-web/js/app.js` (generated Android WebView bundle)
- `app/build.gradle` (versionCode 31860, versionName 3.19.1-android-v50.0)

## Verification

Focused OpenCode regression suite:

`node --test --test-force-exit tests/opencode-jsonl-error-v46.test.js tests/opencode-exec-lifecycle-v44.test.js tests/opencode-performance.test.js tests/opencode-routing.test.js tests/opencode-silent-execution-v47.test.js tests/opencode-output-cursor-v48.test.js`

Result: **87 passed, 0 failed**.

JavaScript syntax checks passed for canonical source, desktop bundle, and Android WebView bundle. Both bundles were regenerated from canonical source modules.

## Limitations

- No APK was built or installed in this environment.
- Actual OpenCode JSONL todo payload shape can vary by CLI version/tool. The parser intentionally imports only recognized structured arrays; it does not guess a plan from assistant prose.
- Device testing is still required to confirm the user's installed OpenCode version emits the expected tool lifecycle and todo events during real coding tasks.
- Waiting messages mean only that no new CLI output was observed while the process had not exited; they do not claim whether the provider, network, or a tool is specifically responsible.
