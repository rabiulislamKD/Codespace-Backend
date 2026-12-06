# Phase 11 test report — CodeSpace × AntiGem

Date: 2026-11-24. Environment: Android/Termux workspace, Gradle 8.9, JDK 17,
Node 24.7.0. Results are factual: anything not executed is marked NOT TESTED.
No physical-device claim is made.

## Automated suites

| Suite | Command | Result |
| --- | --- | --- |
| All CodeSpace JS tests | `node --test tests/*.test.js` (in `codespace-core-3.18.4`) | **325 tests, 325 pass, 0 fail** |
| AntiGem v47.7 regression tests | `antigem-opencode-bridge.test.js`, `antigem-opencode-fixes.test.js` | PASS (updated to the Phase 11 event contract) |
| Phase 11 reliability tests | `antigem-phase11-reliability.test.js` | **17/17 pass** |
| Bridge binary integrity | SHA-256 of bundled `.so` | `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014` — matches pin |
| UI preservation | SHA-256 of `index.html`, CSS and composer module vs baseline ZIP | identical |
| Secret scan | source grep for common token patterns | only an upstream Go **test fixture** string; no real credential |
| GPL provenance | `LICENSE`, `NOTICE.txt`, `UPSTREAM.md`, pinned commit, complete bridge source | PASS |
| Gradle debug build | `gradle assembleDebug --no-daemon --offline` | **BUILD SUCCESSFUL** (50 tasks, 5m50s; incremental re-run 1m14s) |
| GPL archive task | `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` | **BUILD SUCCESSFUL**; archive contains license, notices, pinned bridge source and all modified Phase 11 sources |
| APK contents | `unzip -p app-debug.apk assets/codespace-web/js/app.js \| grep bridge.event-stream.closed` | present; bundled client matches source SHA-256 |

Note: on a freshly extracted tree the pre-existing `termux-integration.test.js`
fails two checks because the merged Android manifest has not been generated yet.
After the Gradle build produced `app/build/intermediates/merged_manifest/debug/...`,
the full suite passes 325/325. This is an artifact-ordering effect, not a
Phase 11 code change.

## Capabilities actually exercised by tests

- **Agent lifecycle / CLI fallback:** a thrown native start and a rejected event
  subscription both reach the unchanged local CLI path. A verification error
  after the prompt is *not* re-sent to the CLI (duplicate suppression).
- **Session persistence / recovery:** persisted session IDs are reused; an
  explicit mismatched read-back creates a new real session with the active
  workspace `location.directory`; session IDs are persisted in chat state.
- **Event streaming:** text deltas/ended, reasoning, tool lifecycle, provider
  errors, malformed frames, duplicate replay, stream reconnect notices and
  `closed` → real `/events/start` resubscribe.
- **Multiple sessions:** two concurrent chats keep isolated text, tools and
  permission replies; Kotlin uses a concurrent session set and generation guard
  (static audit); per-session unsubscribe is tested in JS.
- **Tool execution:** live tool events are recorded per call ID; the final
  answer and tool states are re-read from persisted OpenCode messages. Persisted
  tool errors and missing answers make the run `FAILED`; a completed tool state
  and real answer make it `COMPLETED`.
- **Permission handling:** `permission.asked` goes through the existing
  `approve()` dialog and posts `once`/`reject` to the real reply endpoint; no
  `autoApprove` or `bypassPermissions` path exists in the bridge client.
- **Cancellation:** the real interrupt endpoint is called for the session only;
  confirmation is bounded (test proves a hung interrupt does not hang the run).
- **Workspace isolation:** workspace is resolved before bridge start, recorded,
  reconciled on reuse, and a switch is rejected while tasks are active.
- **Android compatibility (static):** loopback bind `127.0.0.1:18764`, dynamic
  framed header, SHA-256-verified staged binary, atomic install, graceful
  shutdown, Activity listener cleanup, no new permissions/dependencies.
- **Existing CLI compatibility:** all original `/opencode/*` routes and the
  single-composer tests remain present and passing.

## NOT TESTED (device-dependent)

- Physical device install/launch and Termux `RUN_COMMAND` permission prompt.
- Real bridge process start, first-run binary staging and real `/api/health`.
- Live SSE from a logged-in OpenCode server, heartbeat behaviour and forced
  disconnect/reconnect against the real Go process.
- Live permission dialog round trip and live Stop → interrupt round trip.
- Live model turn and paid-provider compatibility. v47.7 recorded OpenCode
  HTTP 429 / `provider.free-limit`; no quota was replenished in this phase.
- Restore of an existing OpenCode session across an actual app process restart.

These paths are implemented and covered by static/VM tests where possible, but
they are **not** reported as device-verified.

## Security checks performed

1. Bridge binary checksum and AArch64 ELF header verified; upstream source tree
   unchanged and complete.
2. No static auth token; 12-char `SecureRandom` token framed as `x-ag<token>_9qx`,
   matching upstream; token recovery reads the bridge's own file and never logs it.
3. Loopback-only launch (`--bind 127.0.0.1`), no remote service fallback added.
4. Shell interpolation uses POSIX single-quote escaping; path guard rejects raw
   and encoded traversal; only `/api/opencode/x` calls are proxied.
5. No new auto-approval; `autoApprove` from the legacy CLI path remains ignored
   on the bridge path; sensitive operations stay in existing CodeSpace controls.
6. No new Gradle/Go/npm dependency; no network downloads added to the build.
7. GPL-3.0 license, notices, upstream pin and build script retained; the GPL
   archive now also contains both modified Kotlin integration files, the client
   and the capability matrix.

## Artifact verification

Hashes of the final archives, APK and reports are in
`SHA256SUMS-ANTIGEM-PHASE11.txt` (generated after packaging).
