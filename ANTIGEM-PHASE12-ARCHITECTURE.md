# AntiGem × CodeSpace Phase 12 — Autonomous Coding and Self-Repair Architecture

## 1. Scope

Phase 12 adds a **headless** autonomous repair workflow to the existing Phase 11 AntiGem integration. It does not rebuild or fork the AntiGem bridge, does not add UI controls, and does not replace CodeSpace's normal chat path.

A user types a problem into the existing composer (for example, `Fix the failing test in src/math.js`). Conservative intent detection routes clear repair requests to the Phase 12 engine; all other messages keep the unchanged Phase 11 OpenCode path.

The engine must prove a repair with real file re-reads, real git diff/status and real command exit codes. An agent saying "fixed" is never sufficient.

## 2. Foundation reused from Phase 11 and upstream

| Existing capability | Phase 12 use | Evidence |
| --- | --- | --- |
| `runOpenCodeAntiGemNative(prompt, sess, signal)` | Creates and drives **real OpenCode sessions** with SSE, tool results, permission replies and interruption | `codespace-core-3.18.4/src-js/29-antigem-native.js` |
| Multi-session routing | Each role (Inspector, Diagnostician, Repair, Test, Reviewer) receives its own fresh session; explicit artifacts are passed between prompts, never private transcripts | `29-antigem-native.js` runs map, `30-antigem-phase12-engine.js` `agent()` |
| `localProjectUnderstand()` | Real project type/framework/language/manifest/entry-point discovery | `app/src/main/java/com/codespace/android/MainActivity.kt` |
| `/fs/list`, `/fs/read`, `/fs/search`, `/fs/write` | Real workspace inspection and permission-controlled modification | `MainActivity.kt` local API router |
| `/git/status`, `/git/diff` | Real user-change detection and before/after comparison | `MainActivity.kt` |
| `/run` | Real local terminal execution with existing approval control | `MainActivity.kt` |
| `approve(title, preview, key)` | Plan and rollback consent using the existing dialog, without meta auto-approval | `codespace-core-3.18.4/src-js/07-meters-approvals.js` |
| Pinned bridge `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed` | Unchanged byte-for-byte; Phase 12 is Kotlin/JS glue only | `app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so` SHA-256 `1729db4a…9014` |

## 3. Components

### 3.1 Intent routing (`19-activitybar-composer.js`)

`runOpenCodeAndroidLocal()` checks `window.phase12DetectIntent(text)` before the normal native call. Detection is deliberately conservative: an explicit `fix:`, `repair:`, `autofix:` or `phase12:` prefix always routes; otherwise both a repair verb and a problem noun must be present. Normal coding chats and CLI compatibility are untouched.

### 3.2 Internal read-only context route (`/phase12/context`)

Returns the existing scanner's `localProjectUnderstand()`, `activeWorkspaceState()` and JGit status in one read-only call. It adds no UI and exposes no token. If an older APK lacks the route, the engine falls back to real `/workspace/state`, `/dev/health` and `/git/status` APIs.

### 3.3 Inspection (`window.phase12Internals.inspect`)

Uses only real workspace data:

- recursive file list + scanner `importantFiles`, `entryCandidates` and manifests;
- manifest contents read with `/fs/read` and parsed for scripts/dependencies;
- real log files discovered by path and read with a size cap;
- error lines and `file:line[:col]` / Python traceback locations extracted from the user text and logs;
- candidate source files read at the reported lines;
- `/fs/search` for a distinctive error token;
- relative import edges traced between known files;
- dirty files captured from real git status;
- safe verification commands derived from scanner commands, package scripts, Gradle, Go and Python manifests.

No project layout is assumed. Every claim carries a path/snippet evidence object.

### 3.4 Diagnosis and planning

The deterministic diagnostic layer classifies findings as **confirmed** (error location plus absent symbol, syntax marker, assertion marker or dependency conflict backed by a manifest) or **hypothesis**. The Inspector and Diagnostician role sessions then reason over explicitly supplied artifacts.

The plan contains only affected, non-sensitive files. Dirty files without confirmed evidence are excluded and listed under `preserveUserChanges`. Sensitive paths (`.env`, `.git/`, `.ssh/`, keys, credentials) are never repair targets.

### 3.5 Consent and snapshots

Before any modification, the existing `approve()` dialog shows the problem, confirmed causes, hypotheses, exact file list and verification commands. Dismiss means deny; no snapshot and no edit occur.

After approval, a pre-change snapshot stores exact file contents in **app-private** storage (`filesDir/phase12`) through new internal routes `/phase12/snapshot/save` and `/phase12/snapshot/load`. Sensitive paths are rejected and file/count limits apply. Snapshots never enter the workspace. The pre-change git state is captured so existing user changes are not mistaken for new ones.

### 3.6 Five real agent sessions

`agent(role, prompt, existingSessionId)` calls `window.runOpenCodeAntiGemNative` with a fresh `{}` session object, except for the bounded correction pass which reuses the repair session ID. A result counts only when `ok === true`, `state === 'COMPLETED'` and `engine === 'antigem-opencode-bridge'`; CLI fallback is rejected for orchestration.

Prompt chain (explicit coordination, isolated contexts):

1. **Inspector** — read-only evidence summary from inspection artifacts.
2. **Diagnostician** — receives user problem + Inspector text + deterministic findings; labels CONFIRMED vs HYPOTHESIS and plans minimal changes.
3. **Repair** — receives root cause + exact allowed file list; edits through its own AntiGem/OpenCode tools. Permission events continue to use the Phase 11 dialog path.
4. **Test** — receives parent verification commands/results and reports actual failures; instructed not to modify files.
5. **Reviewer** — receives repair report, test report and independent verification; decides whether evidence is sufficient.

Session IDs are recorded in repair history. No simulated agent names or fabricated tool results are used.

### 3.7 Verification engine

After repair, the engine re-reads every snapshotted file, obtains real git status/diff, and runs derived test/build commands through `/run`. A repair is successful only when:

- at least one safe command ran;
- every command exited 0 without timeout;
- no distinctive original-error token remains in output;
- no new error lines appear;
- at least one allowed file actually changed;
- no **new** unrelated workspace change appeared (pre-existing user changes are excluded via the snapshot baseline).

If verification fails once and files changed, the engine sends the real failing output to the same repair session for one bounded correction, then repeats verification. A second failure triggers rollback.

### 3.8 Rollback and history

Rollback requires a separate approval, loads the app-private snapshot and restores each file with permission-controlled `/fs/write`. Records are appended to a capped app-private history (`/phase12/history/append`, `/phase12/history/list`) with status, plan, verification and rollback outcome.

## 4. Security and privacy

- No token, API key, provider credential or bridge secret is read, logged or stored by Phase 12.
- Bridge remains loopback-only; Phase 12 never opens a socket.
- No automatic approvals. `approve()` is called with no meta for plan/rollback, so existing modes decide; native writes and OpenCode permission events remain gated.
- No dependency installs, network fetches, deletions or Git writes are initiated by the engine.
- Snapshot path guard and sensitive-path filter prevent secret material from being copied to app-private storage.
- UI assets, composer buttons, providers, credentials, CLI fallback and pinned upstream sources are unchanged.

## 5. Deliberate non-goals

- Persistent memory, checkpoints-as-memory, generic upstream file/Git endpoints and plugins are not integrated.
- Existing CodeSpace advisory multi-agent stages remain advisory provider calls, not Phase 12 role sessions.
- Physical-device verification (live Termux permission prompt, live bridge SSE, live model turn) is **not** claimed.
- Agent text is never treated as proof of a real repair.

## 6. Failure model

| Failure | Result |
| --- | --- |
| User denies plan | `DENIED`, no files changed |
| No affected file from real evidence | `FAILED` with explicit error, no edits |
| Agent returns CLI fallback or non-completed state | `FAILED`, no success claim, snapshot rollback if created |
| Verification fails | one bounded correction, then `REPAIR_FAILED` + rollback |
| New unrelated changes detected | verification fails → correction/rollback |
| Snapshot unavailable | workflow aborts before any edit |

## 7. File map

- `codespace-core-3.18.4/src-js/30-antigem-phase12-engine.js` — engine and internals.
- `codespace-core-3.18.4/src-js/19-activitybar-composer.js` — intent routing only.
- `app/src/main/java/com/codespace/android/MainActivity.kt` — five internal routes and app-private snapshot/history helpers.
- `app/build.gradle` — GPL archive includes all Phase 12 integration sources and reports.
- `codespace-core-3.18.4/tests/antigem-phase12-autonomous-repair.test.js` — real-fixture regression suite.
