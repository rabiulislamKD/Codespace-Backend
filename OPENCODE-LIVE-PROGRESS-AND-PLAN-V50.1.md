# OpenCode live progress and plan fixes — v50.1

## Changes

- Parse the documented `opencode run --format json` `tool_use` shape, including `part.callID`, `part.state.status`, `part.state.input`, `part.state.title`, and `part.state.time`.
- Treat completed-only `tool_use` events as completed activity immediately. Do not leave the new feed row with an `is-live` state.
- Reuse the same feed row when repeated pending/running updates for the same tool call are received.
- Recognize failed and cancelled tool states distinctly; cancelled activity ends with the skipped visual state.
- Close wait/progress, model-step, tool, and assistant-writing rows on step finish, process exit, provider failure, or timeout.
- Use native tool timing when present to show the actual tool duration in the completed activity row.
- Accept native todo/update-plan payloads with cancelled states and explicit empty arrays; an empty todo list clears a previous plan rather than leaving stale steps visible.
- Extend the CodeSpace `update_plan` MCP tool to preserve cancelled status and allow an explicit empty list to clear the panel. The MCP tool description now tells OpenCode to prefer this shared CodeSpace plan panel over a separate native todo list for multi-step work.
- Add a neutral, struck-through appearance for cancelled plan items.
- Bump Android app metadata to versionCode `31861`, versionName `3.19.1-android-v50.1`.

## Configuration safety

This version does **not** force `experimental.todo` in OpenCode configuration. OpenCode's `OPENCODE_CONFIG` overlay is loaded before project configuration; forcing an `experimental` object there can unintentionally shadow other user experimental settings. CodeSpace already exposes its own `update_plan` tool through the per-run MCP gateway, so it can update the visible plan without changing Termux's global or project configuration. Native OpenCode `todowrite` events continue to be accepted when the user has independently enabled that feature.

## Event/UX limitation

The non-interactive CLI JSONL stream commonly emits `tool_use` only after a tool has completed. v50.1 therefore presents a truthful completed activity row when that event arrives; it cannot show the exact live progress inside a long-running tool from this event stream alone. Model-step boundaries, waiting status, and CodeSpace `update_plan` changes remain visible while the run is active.

## Verification

- Regression tests cover the documented CLI JSONL event shape, tool completion state, native tool duration, no stale live rows at process exit, repeated running updates, cancelled tool events, cancelled plan items, empty todo-list clearing, and the CodeSpace MCP plan route.
- Focused test suite and JavaScript syntax checks are recorded in the release report delivered with this archive.
- Android APK build and physical-device execution are not claimed by this source-only package.
