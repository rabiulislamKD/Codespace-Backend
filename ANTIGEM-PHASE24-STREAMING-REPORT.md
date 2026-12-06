# Phase 24 — Streaming Report

App-level streaming tests are **BLOCKED** (no UI automation). Source evidence:

- OpenCode streaming is surfaced through feed rows (`feedPush`/`feedSet`, `12-live-activity-ui.js:32-70`), not incremental `.amsg` tokens; final `.amsg` is appended once at `19:638-645`.
- AntiGem bridge event ingress routes by session ID (`29:145-159`, `:230-231`); text deltas feed `AntiGem bridge: writing…` rows (`29:239-251`).
- CLI fallback polls NDJSON by byte offset (`19:326-393`) and reports `[OPENCODE_EXEC_V44]` events.
- Remote SSE parser (`19:585-607`) accepts events by `type` only; no session-ID guard (documented risk, not changed).

Device verification requires observing `#maActivityFeed .ma-feed-row` updates before completion and checking duplicate suppression/reconnect. See device record.
