# Phase 11 implementation report — CodeSpace × AntiGem

Date: 2026-11-24.
Baseline: `CodeSpace-v47.7-AntiGem-OpenCode-Final-Full-Source.zip` and
`...-GPL-source.zip` supplied by the user.
Upstream: `Santoshkurmi/antigem` at pinned commit
`3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed` (verified by a fresh `git clone`
and `git log -1`), GPL-3.0.

## Stage 1 — inspection

- Audited the upstream Go bridge (`agy_ide_bridge/`) with source-level evidence
  for routes, OpenCode process supervision, session pass-through, SSE relay,
  permissions, cancellation, memory/checkpoints/plugins and Android support.
- Audited the v47.7 CodeSpace integration: Kotlin supervisor, WebView client,
  local API routes, tests, GPL packaging and the pinned ARM64 bridge binary.
- Key verified facts:
  - The bridge **reverse-proxies** real OpenCode session APIs
    (`/api/opencode/x/{path}` → OpenCode `/api/{path}`, SSE included);
    `opencode serve` is one shared process with a random loopback port/password.
  - There is **no** upstream bridge-side SSE generator, no OpenCode permission
    approval endpoint, no functional `/api/abort`, no bridge-side OpenCode
    subagent invocation, and no automatic repository-wide relevant-file selector.
    Claude/Codex permission and subagent APIs belong to different agent backends.
  - Upstream memory/checkpoint/plugin systems are real but were **not** copied:
    they store data outside the CodeSpace workspace, require new consent/UI and
    are not part of the documented OpenCode chat path.
  - The v47.7 integration had concrete reliability defects: global SSE session
    filter (broke multi-chat), finite reconnect loop with no watchdog, workspace
    changes ignored on reuse, optimistic stop, unguarded start exceptions,
    missed early permission events, non-atomic binary staging, token mismatch
    after prefs reset, and success reporting without tool-result verification.

## Stage 2 — capability matrix

`ANTIGEM-CODESPACE-CAPABILITY-MATRIX.md` records 17 capabilities with upstream
source/API evidence, CodeSpace status, missing functionality, dependencies,
security, Android and GPL implications, complexity and classification.
Decisions: implement A/B fully where the upstream contract supports it, implement
C as observation + verification of *real* OpenCode tools through existing
permission-controlled CodeSpace APIs, implement D only for real workspace/session
context, and do not invent memory or subagent APIs.

## Stage 3 — Priority A (agent reliability)

All changes are in the CodeSpace glue layer; the upstream bridge binary and
source are byte-identical to v47.7.

**`app/src/main/java/com/codespace/android/AndroidAntiGemOpenCodeBridge.kt`**

- `start()` now validates the workspace, records it in app-private preferences,
  reconciles the framed auth token from the bridge's persisted token file after
  a 401, refuses a workspace switch while tasks are active, gracefully stops and
  relaunches with the new `--dir`, and returns JSON errors from *every* failure
  path (so the JS client can use the existing CLI fallback).
- `stageBinary()` verifies the packaged asset against the pinned SHA-256 locally,
  skips re-staging when the installed binary already matches, writes base64 and
  the decoded binary to temporary files, verifies the decoded SHA-256 on device,
  then installs atomically with `mv -f`.
- `stop()` requests upstream `/api/shutdown`, polls health, falls back to a
  cmdline-verified PID kill and reports the **actual** final state instead of
  unconditional success.
- SSE reader: one shared `/api/opencode/x/event` connection with a thread-safe
  set of subscribed session IDs; per-event session filtering; a generation
  counter so stale readers cannot clobber new subscriptions; a 45 s read timeout
  matching the upstream 15 s heartbeat; unbounded bounded-backoff reconnection
  while any run is live; `connected`/`reconnecting`/`closed` notices; dedupe key
  includes session ID.
- `call()` now rejects raw and URL-encoded dot-segment traversal, absolute URLs,
  fragments, backslashes and control characters — not just bad prefixes.
- `status()` exposes the recorded workspace and number of subscribed sessions.

**`app/src/main/java/com/codespace/android/MainActivity.kt`**

- `/opencode/bridge/events/stop` accepts a `sessionId` so one finishing chat
  never unsubscribes another.
- `onDestroy()` clears the event listener and subscriptions so the singleton
  reader cannot retain a destroyed Activity/WebView.

**`codespace-core-3.18.4/src-js/29-antigem-native.js`**

- Status/start calls are inside the guarded flow; native failures reach the
  unchanged CLI fallback through a single error path.
- Subscribes to events **before** prompting and verifies the subscription reply.
- Bounded interruption confirmation against the real `/session/{id}/interrupt`.
- Per-session text keys include `assistantMessageID`; live tool states are
  tracked per tool call; bridge-level stream notices are broadcast to live runs
  and `closed` triggers a real resubscribe.
- A completed turn is accepted only after the persisted OpenCode messages are
  read back: answer text must exist and no persisted tool state may be an
  error/failure. Otherwise the result is `FAILED` with a
  `providerError.type = bridge-verification`. No change is reported successful
  without this verification. A verification transport error after the prompt
  is reported as a failure, never re-sent via the CLI.

## Stage 4 — Priority B/C (orchestration and tools)

- Multiple chats can now run concurrently: JS already kept per-session runs;
  Kotlin now routes events per subscribed session and unsubscribes per session.
- Duplicate prompts in the same session are rejected with
  `state = DUPLICATE_SUPPRESSED` before any bridge call.
- Stale persisted session IDs are detected from an explicit mismatched read-back
  and replaced with a newly created session carrying the real workspace
  `location.directory`.
- Tool execution remains inside OpenCode (the only genuine upstream mechanism).
  CodeSpace observes real tool events and persisted tool states; file, git,
  terminal and build/test operations continue to use existing, permission-
  controlled CodeSpace APIs. No upstream generic file/git endpoint is exposed.

## Stage 5 — Priority D (context)

- Workspace directory from the bridge is used for new sessions; session text is
  keyed per assistant message so long turns keep all context parts; persisted
  OpenCode messages are the source of truth for the final answer and tool state.
- CodeSpace's existing private attachment context and continuation notes in
  `19-activitybar-composer.js` are unchanged. No persistent memory subsystem
  was added (upstream app default is off; the mission forbids invention).

## Stage 6 — tests and security checks

- New `tests/antigem-phase11-reliability.test.js` (17 functional/static tests)
  exercises lifecycle, streaming, multi-session isolation, duplicate suppression,
  tool-error verification, persistence, cancellation and Android supervisor
  invariants. Existing AntiGem tests were updated to the new event contract.
- Static audits: loopback-only bind, dynamic framed header, no static token,
  no auto-approval, no remote routing, UI assets byte-identical to baseline,
  bridge binary SHA-256 unchanged, GPL source tree complete.
- Device-dependent behavior (live bridge start, Termux permission prompt, real
  SSE from a logged-in account, live permission dialog and full AI turns) is
  **not** claimed as verified. See `ANTIGEM-PHASE11-TEST-REPORT.md`.

## Stage 7 — build and packaging

Gradle `assembleDebug --no-daemon --offline` completed with **BUILD SUCCESSFUL**
(50 tasks; the initial build took 5m50s, a final incremental rebuild after the
checksum-formatting fix took 1m14s). APK:
`app/build/outputs/apk/debug/app-debug.apk` (65,556,475 bytes), copied to
`CodeSpace-AntiGem-Phase11.apk`. The packaged `assets/codespace-web/js/app.js`
and `29-antigem-native.js` were verified to contain the Phase 11 client.

`buildAntiGemOpenCodeGplArchive --no-daemon --offline` completed with
**BUILD SUCCESSFUL**. The archive
`app/build/gpl/CodeSpace-AntiGem-Phase11-GPL-source.zip` was verified to include
the pinned GPL bridge source, `LICENSE`, `NOTICE.txt`, `UPSTREAM.md`, the
modified `AndroidAntiGemOpenCodeBridge.kt`, `MainActivity.kt`, the Phase 11 JS
client and `ANTIGEM-CODESPACE-CAPABILITY-MATRIX.md`. No new dependency was
introduced (`package.json` and `go.mod` are byte-identical to the baseline).

Final hashes are recorded in `SHA256SUMS-ANTIGEM-PHASE11.txt`.

## Deliberately not changed

- No UI markup/CSS/new controls; no voice/microphone code.
- No existing AI provider, credential, API key or remote fallback changes.
- No CLI route removed; the OpenCode CLI fallback remains the default recovery.
- No new Gradle dependency, Go module dependency or third-party library.
- Upstream bridge source/binary and GPL notices remain untouched.

## Known limitations

- Live-device verification is unavailable in this environment; v47.7's
  OpenCode free quota was also exhausted (HTTP 429), so no live model turn was
  exercised. All event-driven paths were tested against realistic pinned
  upstream event shapes, not a live server.
- Kotlin behavior is audited statically because no Android JUnit harness exists
  in this project; JS behavior is executed in `node:test` VM fixtures.
- First bridge staging still uses ~150 Termux `RUN_COMMAND` calls; the new hash
  check removes repeated staging once the verified binary is installed.
