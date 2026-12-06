# AntiGem × CodeSpace capability matrix — Phase 11

Audit date: 2026-11-24.
Upstream: `https://github.com/Santoshkurmi/antigem`, pinned commit
`3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed` (verified by `git log -1` in a fresh
clone). Upstream source is GPL-3.0 (`LICENSE`, `README.md:494-498`).
Baseline: `CodeSpace-v47.7-AntiGem-OpenCode-Final-Full-Source.zip`, which bundles
the real pinned Go bridge binary (SHA-256 `1729db4afb39247c9d370...f9014`,
ELF64 AArch64) and its complete corresponding source.

**Method note.** Every claim below was checked against source at the pinned
commit or against the v47.7 working tree. Capabilities that exist only as
stubs, prompt text, declarations or a different upstream agent (Claude/Codex)
are explicitly marked as such. CodeSpace does not claim them. Paths prefixed
`UP:` are upstream; `CS:` are CodeSpace.

---

## 1. Agent orchestration / process supervision

- **Classification:** Partially supported (bridge supervisor real; orchestration mostly not upstream).
- **Upstream:** `UP:agy_ide_bridge/main.go:343-552` (mux), `UP:pkg/opencode/manager.go:1-9,39-68,282-420` (one shared `opencode serve`, single-flight `Ensure()`, process-group stop). Hub supervisor `UP:pkg/hub/manager.go:440-524,730-755`; Claude/Codex process managers are separate agent backends.
- **API:** `/api/opencode/status|start|restart|stop`, `/api/status`, `/api/shutdown`, `/api/instances`.
- **CodeSpace:** `CS:AndroidAntiGemOpenCodeBridge.kt:56-163` supervises the bridge through Termux and starts OpenCode once; `CS:MainActivity.kt:2170-2185` exposes six local routes.
- **Missing:** Upstream has no generic task queue/scheduler. No bridge-side agent-to-agent delegation for OpenCode: `UP:pkg/scanner/scanner.go:239-278` only *declares* subagent tools and no invocation implementation exists. App-side task orchestration exists in the *upstream Android app* (`UP:app/.../jarvis/JarvisTasks.kt:165-265`), not in the bridge or CodeSpace.
- **Dependencies:** Termux `RUN_COMMAND`, one loopbound Go process, OpenCode CLI.
- **Security:** Process launch uses POSIX single-quote escaping; keep bridge loopback-only; no remote dispatch.
- **Android:** Bridge built `GOOS=android GOARCH=arm64 CGO_ENABLED=0`; Android DNS and `faccessat2` workarounds present (`UP:pkg/androiddns`, `UP:pkg/config/config.go:101-149`).
- **GPL:** Bridge binary and source are GPL-3.0; modifications to CodeSpace glue do not change that.
- **Complexity:** Medium. Phase 11 work: harden lifecycle, no invented orchestration.

## 2. OpenCode session management

- **Classification:** Partially supported.
- **Upstream:** `UP:pkg/opencode/manager.go:465-512,543-576` — the bridge *reverse-proxies* all `/api/opencode/x/{path}` calls to OpenCode; it does not implement session CRUD itself. AGY conversations are transcript-based (`UP:pkg/handlers/handlers.go:185-203,310-357`) and belong to the AGY Hub, not OpenCode in CodeSpace.
- **API:** `POST /session`, `GET /session/{id}`, `GET /session?limit=...`, `POST /session/{id}/prompt`, `POST /session/{id}/model`.
- **CodeSpace:** `CS:29-antigem-native.js:93-232` creates, reuses, verifies and prompts real sessions; `sess.openCodeSessionId` persists across turns.
- **Missing:** Session verification result was ignored; no in-flight duplicate guard; no session re-validation when a persisted ID is stale; bridge workspace was not checked on reuse.
- **Dependencies:** OpenCode server persisted session files; CodeSpace session storage.
- **Security:** Session IDs are user/chat local; must never be shared across chats; encode in URLs.
- **Android:** SAF mirror affects the directory passed as `location.directory`.
- **GPL:** Client glue is CodeSpace code; upstream contract is GPL.
- **Complexity:** Medium — Phase 11 implements verification, dedupe and workspace reconciliation.

## 3. Context and conversation handling

- **Classification:** Partially supported.
- **Upstream:** Hidden/global context and explicit `@` file mentions in the upstream app (`UP:app/.../data/context/GlobalContext.kt:136-236`, `UP:.../ui/chat/ChatScreen.kt:2614-2630`). Bridge prompt compilation (`UP:pkg/scanner/scanner.go:336-421`) is for the AGY Hub path.
- **API:** Prompt text is the transport; no "context API" upstream.
- **CodeSpace:** `CS:19-activitybar-composer.js:540-571` assembles private attachment context and continuation note; `CS:29-antigem-native.js:129-144,230-232` accumulates streamed text and fetches persisted messages.
- **Missing:** No automatic repo-wide "relevant file" selector exists upstream — do not invent one. Text part key ignored `assistantMessageID`; session memory beyond persisted session ID was not explicit.
- **Dependencies:** Existing CodeSpace context builder, OpenCode session store.
- **Security:** Private context must stay in the prompt; never echo it in the answer.
- **Android:** Workspace paths must be resolved through `antiGemResolveWorkspace()`.
- **GPL:** N/A for CodeSpace context builder.
- **Complexity:** Low–Medium — Phase 11 fixes part keys and verifies persisted context.

## 4. Tool execution

- **Classification:** Partially supported (real, but executed by OpenCode, not reimplemented).
- **Upstream:** File/git/search/terminal tools run inside OpenCode; the bridge exposes generic file and git REST endpoints (`UP:main.go:426-484`, `UP:pkg/handlers/handlers.go:1362-1658`, `UP:pkg/git/service.go:158-801`). These generic endpoints have **no complete workspace sandbox** (exact-folder protection only in `fs_explorer.go:36-69`), so CodeSpace does not expose them.
- **API:** OpenCode tool events on `/api/opencode/x/event`; permission replies through `/session/{id}/permission/{id}/reply`.
- **CodeSpace:** Tool events update the activity feed (`CS:29-antigem-native.js:145-148`); all file/git/terminal operations remain in the existing permission-controlled CodeSpace native APIs.
- **Missing:** No explicit tool-result verification before reporting success; tool errors were not surfaced in the final result.
- **Dependencies:** OpenCode tool execution + SSE; CodeSpace permission UI.
- **Security:** Never auto-approve; treat tool output as untrusted data; keep bridge generic file endpoints unexposed.
- **Android:** Termux needed for OpenCode CLI; SAF mirror for project files.
- **GPL:** Avoid copying upstream generic file handlers (different trust model).
- **Complexity:** Medium — Phase 11 adds real tool-result collection and verification.

## 5. Tool-result / event streaming

- **Classification:** Partially supported.
- **Upstream:** No native SSE endpoint; OpenCode SSE is reverse-proxied with `FlushInterval: -1` (`UP:pkg/opencode/manager.go:476,543-576`). Reconnect-with-`since` exists only for Claude/Codex WebSockets (`UP:pkg/claude/handlers.go:243-250,304-317`, `UP:pkg/codex/handlers.go:213-237,281-324`) — not for OpenCode. Upstream client expects ~15 s heartbeat / ~60 s dead stream (`upstream-android-client/.../OpenCodeBridgeClient.kt:105-110,148-175`).
- **API:** `GET /api/opencode/x/event` (`text/event-stream`).
- **CodeSpace:** `CS:AndroidAntiGemOpenCodeBridge.kt:234-288` SSE reader with dedupe; `CS:29-antigem-native.js:80-91,118-178` per-session routing.
- **Missing:** Single global session filter (multi-session breaks); finite 8-retry limit; no stall watchdog; JS ignored reconnect/closed notices; only one list of seen IDs.
- **Dependencies:** HTTP persistent connection; runOnUiThread JS bridge.
- **Security:** Parse only `data:` lines; never render heartbeat comments as text; no cross-session leakage.
- **Android:** Activity lifetime can outlive the reader; listener must not capture an Activity indefinitely.
- **GPL:** N/A.
- **Complexity:** High — Phase 11 rewrites subscription handling.

## 6. Permission management

- **Classification:** Partially supported (real OpenCode permission events; no upstream bridge permission API).
- **Upstream:** Only Codex has request/reply endpoints (`UP:pkg/codex/handlers.go:22-43,149-162`); Claude has a launch-time mode (`UP:pkg/claude/manager.go:367-376`, never `bypassPermissions`). No OpenCode permission endpoint in the bridge.
- **API:** `permission.asked` SSE event → `POST /session/{sid}/permission/{id}/reply {decision: once|always|reject}` (upstream client contract `OpenCodeChatBackend.kt:979-990`).
- **CodeSpace:** `CS:29-antigem-native.js:149-166` calls the existing `approve()` UI; `autoApprove` from the legacy CLI setting is deliberately ignored.
- **Missing:** Subscription started *after* prompt preparation, so an early permission request could hang; no correlation of reply failure to the run result.
- **Dependencies:** Existing CodeSpace permission dialog.
- **Security:** Explicit user approval only; rejection is the default on error/dismiss. No automatic approvals.
- **Android:** Dialog must run on the UI thread.
- **GPL:** N/A.
- **Complexity:** Low–Medium — Phase 11 subscribes before prompting and checks subscription acknowledgements.

## 7. Background tasks and task interruption

- **Classification:** Partially supported.
- **Upstream:** Hub monitor and install job are in-memory (`UP:pkg/hub/manager.go:440-524`, `UP:pkg/opencode/install.go:282-326`). AGY `/api/abort` is a **stub** (`UP:pkg/handlers/handlers.go:384-393`); OpenCode has session interrupt available only through the pass-through API.
- **API:** `POST /session/{id}/interrupt`; `POST /api/shutdown`.
- **CodeSpace:** Stop routes to the real interrupt endpoint (`CS:29-antigem-native.js:183-188,214-227`); bridge `stop()` killed a PID optimistically (`CS:AndroidAntiGemOpenCodeBridge.kt:157-163`).
- **Missing:** Graceful bridge shutdown and confirmation; interruption acknowledgement; app-backgrounding recovery.
- **Dependencies:** Termux process control; OpenCode session API.
- **Security:** Never kill unrelated processes; verify PID cmdline before signalling.
- **Android:** Process restart is likely; SSE must be resubscribable.
- **GPL:** N/A.
- **Complexity:** Medium — Phase 11 implements graceful stop and bounded interrupt confirmation.

## 8. Error recovery / reporting

- **Classification:** Partially supported.
- **Upstream:** Panic recovery + JSON 500 `UP:main.go:554-638`; OpenCode status exposes `error` and last 20 logs `UP:pkg/opencode/manager.go:514-540`. No shared error schema.
- **API:** Envelope `{ok,status,data,error}`; OpenCode SSE execution events.
- **CodeSpace:** Transport errors handled; CLI fallback on bridge failure.
- **Missing:** Start() exception bypassed CLI fallback; bridge stop always returned success; provider/tool errors not checked before success; no staged-binary integrity check.
- **Dependencies:** Real log tail from Termux (`bridge.log`).
- **Security:** Error text is capped and never includes the token.
- **Android:** Log access via Termux only.
- **GPL:** N/A.
- **Complexity:** Medium — Phase 11 hardens all three paths.

## 9. Session persistence / recovery

- **Classification:** Already supported (with Phase 11 hardening).
- **Upstream:** OpenCode owns persisted sessions; AGY conversations persist via transcript files (`UP:pkg/handlers/handlers.go:185-203`). Bridge memory/checkpoint stores are separate subsystems (see §10-11).
- **API:** `GET /session/{id}`; persisted session ID in CodeSpace chat state.
- **CodeSpace:** `CS:29-antigem-native.js:107-115,192-205` reuses and re-applies the model to a persisted session.
- **Missing:** Invalid/stale ID recovery; no explicit "session restored" evidence in results.
- **Dependencies:** OpenCode storage under the shared workspace; CodeSpace chat persistence.
- **Security:** Session data stays local.
- **Android:** Workspace switch changes the OpenCode storage root.
- **GPL:** N/A.
- **Complexity:** Low.

## 10. Model and provider selection

- **Classification:** Partially supported.
- **Upstream:** Real provider/model config generation `UP:pkg/opencode/providers.go:30-51,101-239,420-561,588-645`; global `/api/models` and `/api/quotas` are empty stubs `UP:pkg/handlers/handlers.go:131-137`.
- **API:** `POST /session/{id}/model`, `POST /session` with `model`, `/api/opencode/providers`.
- **CodeSpace:** Existing providers/keys/model picker preserved; `CS:29-antigem-native.js:16-21,192-204` maps `provider/id` to OpenCode's `model` object.
- **Missing:** No new providers added; upstream `/api/models` stub is not used.
- **Dependencies:** Existing CodeSpace credentials (unchanged).
- **Security:** Never log credentials; do not route to remote services.
- **Android:** Unchanged.
- **GPL:** N/A.
- **Complexity:** Low.

## 11. Workspace awareness

- **Classification:** Partially supported.
- **Upstream:** Config auto-detect and `--dir` (`UP:pkg/config/config.go:36-71`, `UP:main.go:250-256`); OpenCode `cmd.Dir` = workspace (`UP:pkg/opencode/manager.go:342-346`). No central active-workspace registry and no per-conversation workspace binding.
- **API:** `--dir <workspace>` bridge flag; `location.directory` in `POST /session`.
- **CodeSpace:** `CS:MainActivity.kt:3794-3817` resolves SAF mirror/workspace before start.
- **Missing:** Reuse skipped workspace validation; bridge kept serving the old folder after a workspace switch.
- **Dependencies:** CodeSpace workspace state, Termux filesystem access.
- **Security:** Workspace isolation must be preserved; no arbitrary absolute paths from tool output.
- **Android:** SAF mirror is required for provider-managed folders.
- **GPL:** N/A.
- **Complexity:** Medium — Phase 11 records and reconciles the running workspace.

## 12. Agent state management / multi-session isolation

- **Classification:** Missing in upstream bridge; implemented in CodeSpace client.
- **Upstream:** `models.ActiveInstance` and `models.StreamSnapshot` types exist but are unused (`UP:pkg/models/types.go:105-128`); `/api/instances` returns an empty list (`UP:pkg/handlers/handlers.go:124-143`).
- **API:** None upstream for OpenCode; CodeSpace uses `/events/start|stop` + session ID routing.
- **CodeSpace:** JS had per-session runs; Kotlin had a single global filter (bug).
- **Missing:** Multi-subscriber SSE with per-session unsubscribe and duplicate-task prevention — Phase 11.
- **Dependencies:** Thread-safe Kotlin state; deterministic JS run lifecycle.
- **Security:** Cross-chat event leakage and duplicate prompt execution are the primary risks.
- **Android:** Multiple WebView chats share one process.
- **GPL:** N/A.
- **Complexity:** High.

## 13. Persistent memory

- **Classification:** Not suitable for CodeSpace (do not integrate as agent memory).
- **Upstream:** Real bridge-side store with atomic writes (`UP:pkg/memory/store.go:106-166,537-611`), ranking (`UP:pkg/memory/context.go:35-191`), history rewriting (`UP:pkg/memory/history.go:262-470`), memory blocks (`UP:pkg/memory/blocks.go:12-13,115-153,313-337`), HTTP API (`UP:pkg/memory/http.go:12-21`). Upstream app default is **off** (`UP:app/.../data/memory/AgentMemory.kt:42-44`).
- **API:** `/api/memory/*`.
- **CodeSpace:** Not wired (correct — the documented instruction forbids inventing persistent memory).
- **Missing:** Nothing; deliberately excluded. A future opt-in integration would need explicit user consent, retention policy and secret redaction.
- **Dependencies:** N/A.
- **Security:** Persistent cross-session notes can leak secrets; upstream history redaction exists but is not a sandbox.
- **Android:** Paths under `~/.antigem*` — outside CodeSpace workspace.
- **GPL:** Would require GPL notices if code were copied (it is not).
- **Complexity:** N/A (excluded).

## 14. Checkpoints / snapshots

- **Classification:** Not suitable for Phase 11 (real upstream capability, but higher risk and no UI requirement).
- **Upstream:** Shadow-git snapshots with restore/diff and path guards (`UP:pkg/checkpoint/store.go:126-153,443-511`, `UP:pkg/checkpoint/snapshot.go:429-607`, `UP:pkg/checkpoint/cleanup.go:14-205`, tests `checkpoint_test.go:89-234`), Termux git handling (`UP:pkg/checkpoint/git.go:23-85`).
- **API:** `/api/checkpoint/*`.
- **CodeSpace:** Existing local `/fs/history`, `/fs/undo`, `/fs/redo` and `/git/*` APIs (with permissions) remain available.
- **Missing:** No bridge checkpoint API exposed; no new UI controls permitted.
- **Dependencies:** Git in Termux, shadow repository storage.
- **Security:** Restore overwrites files; would need explicit per-file permission. Upstream path guard exists but is not a complete sandbox.
- **Android:** Termux git fallback is compatible.
- **GPL:** Would require full GPL source/notices if integrated (not integrated).
- **Complexity:** High (excluded from this phase).

## 15. Plugins, agent skills, subagents (bridge APIs)

- **Classification:** Not suitable for Phase 11.
- **Upstream:** Plugin/skill managers are real (`UP:pkg/plugins/manager.go:74-142`, `UP:pkg/plugins/http.go:14-31`, `UP:pkg/plugins/agentskills.go:22-32,719-887`, with ZIP path/symlink protections in `package.go:16-248`). Claude subagent APIs are read-only transcript views (`UP:pkg/claude/subagents.go:36-100`, `UP:pkg/claude/handlers.go:103-106`). Bridge-side OpenCode subagent invocation does **not** exist.
- **API:** `/api/custom-plugins/`, `/api/agent-skills/`, `/api/claude/subagents`.
- **CodeSpace:** Existing CodeSpace extension/skills systems preserved; no bridge plugin installation added.
- **Missing:** N/A for this phase. Plugin installation downloads and executes third-party code — outside the "no untrusted instructions" constraint.
- **Dependencies:** N/A.
- **Security:** ZIP-slip/symlink protections exist upstream but installation still changes agent behavior; excluded.
- **Android:** Root split exists upstream; still not appropriate without UI/consent.
- **GPL:** Source would need inclusion if copied (not copied).
- **Complexity:** High (excluded).

## 16. Filesystem, terminal, Git, build/test tools

- **Classification:** Already supported through CodeSpace's existing controlled APIs; upstream generic endpoints not suitable.
- **Upstream:** `UP:main.go:426-484`, `UP:pkg/handlers/handlers.go:1362-1658`, `UP:pkg/git/service.go:158-801`; `rg` search at `handlers.go:1629-1658`.
- **API:** `CS:MainActivity.kt:2222-2238` (`/fs/*`, `/workspace/*`) and `:2398-2413` (`/git/*`) and local terminal; these already enforce CodeSpace permissions/workspace scopes.
- **CodeSpace:** Real file read/write/edit/search, terminal, git, build and test flows exist; OpenCode invokes its own tools and CodeSpace observes results via SSE.
- **Missing:** Only the *verification* link between tool results and the reported outcome — Phase 11.
- **Dependencies:** Existing permission controls.
- **Security:** Do not expose upstream generic file/git endpoints (no complete path sandbox, and they would bypass CodeSpace permissions).
- **Android:** SAF mirror support in CodeSpace paths.
- **GPL:** Not copied.
- **Complexity:** Low — reuse existing APIs.

## 17. Event-driven communication

- **Classification:** Partially supported → hardened in Phase 11.
- **Upstream:** WebView/local API in CodeSpace (`CS:MainActivity.kt:3820-3832`) and WebSocket hub in upstream (`UP:pkg/ws/hub.go:51-68,102-159`); upstream `/ws` explicitly refuses chat prompts (`send_prompt` → error, `hub.go:154-158`).
- **API:** `window.__csAntiGemEvent(JSON)`, OpenCode SSE events.
- **CodeSpace:** Event normalization, dedupe, per-chat run handlers.
- **Missing:** Reconnect notices were ignored; stream closing was terminal; no per-session subscribe/unsubscribe.
- **Dependencies:** WebView JS injection using `JSONObject.quote`.
- **Security:** Validate event shape; cap payloads; never treat event text as commands.
- **Android:** Activity/WebView lifetime handling.
- **GPL:** N/A.
- **Complexity:** High.

---

## Phase 11 implementation decisions

1. **Do not modify or rebuild the upstream Go bridge.** The pinned, checksum-verified binary stays byte-identical; all changes are in the CodeSpace supervisor/client and are covered by the GPL source archive.
2. **Implement Priority A + B in full** where the upstream contract supports it: streaming, lifecycle, cancellation, workspace/token reconciliation, multi-session isolation and result verification.
3. **Priority C is limited to observing and verifying real tools** through OpenCode events and existing CodeSpace permission-controlled APIs. No upstream generic file/git endpoints are exposed.
4. **Priority D is limited to real workspace/session context** already produced by CodeSpace. No persistent-memory subsystem is added (upstream app default is off and the mission forbids invention).
5. **No UI changes, no new settings, no voice, no new providers, no remote routing, no automatic permission approval.**
