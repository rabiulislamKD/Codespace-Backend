# Phase 24 — Session Isolation Report

## 1. Repair

Queued messages previously captured no session ID. If a user queued a message in chat A and switched to chat B before dispatch, `csFlushQueuedMessages()` called `send()` against the then-current session and the message landed in B. Phase 24 now stores `sessionId: curId` in the queue snapshot and restores that session before dispatch when it still exists.

OpenCode user turns are now persisted immediately after being pushed, so an app restart mid-run does not lose the prompt.

## 2. Source evidence

- AntiGem bridge event ingress re-checks session ID (`29:230-231`); CLI fallback uses per-request `reqId` and `sess.openCodeSessionId` (`19:269-275`).
- Final answer is appended to `cur()`'s message array captured at turn start (`19:552`, `:638-645`).
- Session storage: `agent3.state/local/sessions/cur` (`01-core-helpers-state.js`), IndexedDB `my-chat-agent-v3`; app messages have no `id` field (tool calls do).

## 3. Device test status

Two-session isolation, Stop in one session not cancelling the other, and transcript uniqueness are **BLOCKED** without UI automation. See device record.
