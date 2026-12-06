# AntiGem × CodeSpace Phase 12 — Implementation Report

## 1. Baseline

Work started from `CodeSpace-AntiGem-Phase11-Full-Source.zip` (Phase 11 deliverable, based on upstream AntiGem pin `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`). The upstream Go bridge binary and sources were left byte-identical. All Phase 12 changes are in CodeSpace Kotlin/JS glue, tests, reports and the GPL archive definition.

## 2. Files changed

### 2.1 New headless engine

`codespace-core-3.18.4/src-js/30-antigem-phase12-engine.js` (new, 31st numbered client module) implements:

- conservative intent detection (`window.phase12DetectIntent`);
- `window.runPhase12AutoRepair(text, sess, signal)`;
- exposed test internals (`window.phase12Internals`) for context, inspection, diagnosis, planning, snapshot, change scan, verification and rollback;
- five real AntiGem role sessions via the unchanged Phase 11 client;
- explicit plan approval and rollback approval through existing `approve()`;
- app-private snapshot/history calls;
- independent verification with real `/run` output, real git diff/status and real re-reads;
- one bounded correction pass in the same repair session;
- rollback on persistent failure, with no success claim.

### 2.2 Composer routing (no UI change)

`codespace-core-3.18.4/src-js/19-activitybar-composer.js`: one guarded branch in `runOpenCodeAndroidLocal()` routes only detected repair intent to `runPhase12AutoRepair`. Existing native/CLI behavior remains for every other message. No DOM, button, menu, setting, voice or microphone code was added.

### 2.3 Android local API additions (headless)

`app/src/main/java/com/codespace/android/MainActivity.kt`:

- routes: `/phase12/context`, `/phase12/snapshot/save`, `/phase12/snapshot/load`, `/phase12/history/append`, `/phase12/history/list`;
- `localPhase12Context()` reuses `localProjectUnderstand()`, `activeWorkspaceState()` and `localGitStatus()`;
- snapshots are written atomically under `filesDir/phase12`, capped at 200 files and 1 MB per file;
- snapshot path guard rejects traversal and sensitive paths (`.env`, `.git/`, `.ssh/`, `id_rsa`, `.npmrc`, `.aws/`, keystore/credentials);
- history is capped at 50 records and exposes only summaries in list responses;
- no token, bridge auth header, provider credential or private config is touched.

### 2.4 Build and packaging

`app/build.gradle`: GPL corresponding-source archive renamed to `CodeSpace-AntiGem-Phase12-GPL-source.zip`; archive now includes the Phase 12 engine, modified composer, `MainActivity.kt`, bridge supervisor and all three Phase 12 reports. Phase 11 matrix remains included for provenance.

`build-android-web-bundle.cjs` continues to enforce the ordered module set; 31 modules build successfully with `01-core-helpers-state.js` first and `99-pwa-install.js` last. Generated `app.js` and copied fragment files were refreshed.

### 2.5 Tests

`codespace-core-3.18.4/tests/antigem-phase12-autonomous-repair.test.js` (new, 11 tests) uses real temporary git projects and real `node --test` execution. Agent reasoning is scripted, but file changes, snapshots, rollback and test results are real.

Two existing static tests were updated for the intentional module/archive changes: `android-parity-preservation.test.js` (30 → 31 modules, Phase 12 module assertion) and `antigem-phase11-reliability.test.js` (GPL archive regex accepts Phase 11 or Phase 12).

## 3. Behavior walkthrough

1. User describes a problem in the existing composer.
2. Intent detector routes only clear repair requests; otherwise Phase 11 path is unchanged.
3. Engine collects real workspace/project/git evidence and reads candidate files/logs.
4. Inspector and Diagnostician sessions receive explicit artifacts and return real session results.
5. Deterministic classifier labels confirmed causes vs hypotheses; a minimal file list is produced and shown in the existing approval dialog.
6. On approval, exact pre-change contents are snapshotted app-privately.
7. Repair session edits only allowed files via its own AntiGem/OpenCode tools; permission events use the existing dialog.
8. Engine re-reads files, inspects real git diff/status and runs derived safe commands.
9. On first failure, the real failing output is sent to the same repair session once; verification repeats.
10. Test and Reviewer sessions run with explicit artifacts. Success requires independent verification, not their claims.
11. Persistent failure is rolled back with a second approval and reported as `REPAIR_FAILED`.

## 4. Preserved behavior

- No new UI controls, panels, menus, settings, voice or microphone.
- CLI fallback remains for non-repair chat and if the AntiGem bridge is unavailable; CLI fallback is explicitly rejected as a Phase 12 agent result.
- Providers, credentials, local Android execution, workspace access and loopback-only bridge remain unchanged.
- Upstream bridge binary/source, `LICENSE`, `UPSTREAM.md`, `NOTICE.txt`, version files and reproducible build script remain unchanged.
- No automatic permission approvals, no dependency installs, no network fetches, no deletions and no Git writes initiated by the engine.

## 5. Known limitations

- Heuristic confirmation is evidence-based but not a formal static analyzer; the Diagnostician session supplies reasoning, while the engine independently verifies outcomes.
- Verification commands are derived from manifests/scanner output; projects without a safe detectable command cannot be reported successful.
- Live device behavior (Termux permission prompt, real bridge SSE, live model turn, actual on-device test/build execution) is not claimed without a physical Android device.
- The Test and Reviewer sessions are real OpenCode sessions; their prose is advisory only.

## 6. Compliance mapping

| Requirement | Implementation |
| --- | --- |
| Intelligent project inspection | `/phase12/context` + real `/fs/*` reads, scanner manifests, log reads, import tracing |
| Autonomous diagnostics | confirmed/hypothesis classifier + Inspector/Diagnostician sessions |
| Autonomous repair | Repair session with minimal allowed files and existing permission events |
| Verification engine | re-reads, real git diff/status, real command exit codes, original-token comparison, new-error detection |
| Safe repair/rollback | app-private snapshots, baseline git state, separate rollback approval, exact restore |
| Agent orchestration | five real OpenCode sessions with explicit artifact handoff and isolated contexts |
| Permission/security | existing `approve()` + native approval gates; no auto-approvals or secret exposure |
| UI preservation | composer branch only; no asset/DOM/control changes |
| GPL obligations | corresponding-source archive updated with all modified integration sources |
