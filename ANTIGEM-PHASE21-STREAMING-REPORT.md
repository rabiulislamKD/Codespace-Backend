# Phase 21 — Streaming and Process Lifecycle Report

## 1. Real event stream observed

The live CLI run emitted JSONL events incrementally:

1. `step_start` at `1795656413282` with session ID `ses_dea89a0fdffeeo6sQJDcXic8OY`.
2. `text` at `1795656413487` carrying the actual model text `OK` (`"type":"text"` in the JSONL part).

Timestamps differ by ~205 ms, showing real incremental output rather than a single mocked blob. The CLI process exited with code 0, so completion was reported by normal process exit. The one-shot JSON format does not include a separate `session.idle` event; completion is evidenced by exit 0 plus final text event.

## 2. Session identity

Both events carry the same `sessionID`, `messageID` and part IDs, matching the upstream OpenCode event envelope shape. CodeSpace's `29-antigem-native.js` normalizes these events for the chat session; no schema change was made.

## 3. Process lifecycle

- The exact CodeSpace launcher shape uses `bash -lc` + `cd workspace` + `exec opencode run --standalone`, with the CLI tracked as a background child and its real PID recorded in the start marker (`AndroidOpenCodeRuntime.startRun()`).
- The real test process exited 0; no error output was produced.

## 4. Not verified through app

| Check | Status |
| --- | --- |
| Incremental JSONL event delivery from real CLI | **PASS** |
| Completion via exit 0 + final text | **PASS** |
| Stop/cancel through CodeSpace chat path | **BLOCKED** (no UI automation) |
| No stale process after in-app cancellation | **BLOCKED** |
| Multiple session isolation in app | **BLOCKED** |
| SSE reconnect duplicate suppression in app | **BLOCKED** |
| Quota vs auth error distinction in live turn | **NOT TESTED** (no provider error occurred) |

No simulated event stream was counted as proof of app-level streaming.
