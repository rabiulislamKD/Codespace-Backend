# Phase 27 — Backend queue and browser bridge performance hardening

## Change

The browser bridge previously accepted every browser tool request while the extension was connected. Each request allocated a pending promise, timeout, and queue entry. If the extension was slow or stopped responding while its last poll was still considered fresh, callers could accumulate outstanding work until their individual timeouts fired.

`codespace-core-3.18.4/agent-server.js` now caps outstanding browser bridge commands at 64. The cap is checked before allocating the promise/timer or appending to the queue. Excess requests fail immediately with a retry-after-current-work message. Existing per-command timeouts and cleanup of both the pending map and queued command remain unchanged.

## Verification

- `node --check agent-server.js` — passed.
- `node --test tests/browser-bridge-queue-guard.test.js tests/task-center.test.js tests/server-guards.test.js` — 27/27 passed.
- `node verify-server-hardening.cjs` — 31/31 passed.
- `node verify-task-center.cjs` — 15/15 passed.
- `node verify-bridge.cjs` — one pre-existing source-layout assertion failed at `setAgentChromeMode();` in the browser tool dispatch check (line 157). The bridge endpoint, token, action, and queue-related checks preceding it passed. This change does not modify that dispatch code.

## Limits

No live Chrome extension stress test, Android device test, or throughput benchmark was run. This is a bounded-resource safety/performance improvement, not a measured latency claim.
