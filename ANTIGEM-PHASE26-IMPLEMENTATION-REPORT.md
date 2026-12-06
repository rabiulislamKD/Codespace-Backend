# AntiGem Phase 26 — Native Permission Security: Implementation Report

Base: `CodeSpace-AntiGem-Phase25-Fixed-Source.zip`. **Android build: NOT run. Device test: NOT run.** (No Kotlin compiler, Gradle, Android SDK, emulator or device in the work environment.) The Kotlin changes in `MainActivity.kt` have therefore **never been compiled**; they were reviewed by hand and covered by static contract tests only. Compile the project before trusting it.

## What was wrong (verified in the Phase 25 source)
| Finding | Detail |
|---|---|
| `/fs/editbatch` had no native approval | A comment said approval "already happened in the tool UI"; a direct bridge call wrote files with no dialog. |
| `/index/rename` had no native approval | Same, and it wrote each file immediately while scanning (no plan, no rollback). |
| Rename scan could be silently incomplete | `truncated` flag was discarded; oversize/unreadable files were skipped; an unlistable folder was treated as empty. |
| Batch edit read with lossy UTF-8 | Non-UTF-8/binary-looking files could be rewritten corrupted; rollback restored via String. |
| Failing file not in rollback set | A write that failed half-way (truncated file) was never restored. |
| Malformed entries silently skipped; duplicate check was string-exact | `a.txt` vs `./a.txt` bypassed it. |
| Rename replacement used `Regex.replace(text, newName)` | `$` in a new name is a group reference. `\b` mishandled `$` identifiers. |
| Browser upload / CDP had no native approval | Upload copies workspace files into a web page; `cdp_enable` opens a DevTools socket. |

## What changed
- **`WorkspaceTransaction.java` (new, pure Java, no Android deps):** validate whole plan → single native approval → re-read every file (refuse if changed during the up-to-30 s wait) → write + read-back verify each file → on any failure restore every started file (including the failing one) in reverse order, verify each restore, report each failure (`rolledBack:false`, `rollbackErrors:[{path,error}]`, error text says ROLLBACK IS INCOMPLETE). Rejects duplicates (case-insensitive, after normalization), traversal, `.git` internals, binary extensions, NUL/invalid UTF-8, >1 MB files, >8 MB batches, >200 files.
- **`WorkspaceRenamePlanner.java` (new, pure Java):** complete read-only scan and plan. Refuses (nothing written, nothing asked) if the walk was truncated, any scannable file is >1 MB / unreadable / not UTF-8, scan exceeds 32 MB, or >200 files would change. Identifier matching uses look-arounds (`$` aware); replacement text is literal. Lockfiles (`package-lock.json`, `npm-shrinkwrap.json`, `pnpm-lock.yaml`, `yarn.lock`) and `*.min.*` are excluded and reported in `generatedFilesExcluded`.
- **`MainActivity.kt`:** `localFsEditBatch` / `localIndexRename` rewritten as thin plan builders that can only write through `WorkspaceTransaction.execute` with `requestLocalApproval` actions **"Apply batch edit"** and **"Rename symbol"**. `localWorkspaceWrite(rel, content)` kept (now delegates to `localWorkspaceWriteBytes`). `localWorkspaceInventory` now sets `truncated=true` when a folder cannot be listed. New optional rename request field `dry_run` (returns the plan, no approval, no write). Browser: approval added for `upload`, `cdp_enable`, and `cdp_request` (except a small read-only method allow-list).
- **Tests:** see `ANTIGEM-PHASE26-TEST-REPORT.md`. Existing `antigem-phase25-saf-safety` test updated because the internals it grepped moved into the Java engine (same guarantees asserted at the new location).

## Behavior changes you should know about
1. **Smart/auto mode now prompts for batch edits and renames.** The Phase 24 test pins the auto-approve set to single-file writes/creates, so "Apply batch edit" and "Rename symbol" are not routine. Only mode `all` auto-approves them. In `ask` mode the user may see the web UI's dialog and then the native one (double prompt) — the native one is what is enforced.
2. Rename no longer renames inside generated lockfiles/`*.min.*`, and **refuses** instead of skipping when a scannable file is oversize/unreadable/non-UTF-8. The extension list is unchanged.
3. Batch edit rejects entries that give both `content` and `old_text`, non-object entries, non-text fields, `.git/` paths, and invalid UTF-8 files.
4. Failure responses now always include `applied:0, results:[]` (the web client does `r.results.map`). The web client still prints "Applied 0 edit(s)" for `ok:false` without showing `error` — a pre-existing client gap; the JS was deliberately not touched (UI preservation).
5. Browser `upload`, `cdp_enable`, and non-read-only `cdp_request` now show a native dialog in every mode except `all`.

## Rename limitation (not language-aware)
Plain-text, whole-identifier match. It also renames same-named identifiers on unrelated types, words in comments/strings, and keys in JSON/YAML/MD/etc. The response `note` says so and `dry_run` lets callers preview. Review the diff.

## Permission enforcement audit (read from source; enforcement matrix is automated in the Node test)
Gated by native `requestLocalApproval` (denial or 30 s timeout or main-thread call ⇒ `SecurityException` ⇒ 403, action not run): file write/mkdir/delete/rename/undo/redo (device + SAF + JS `localWrite`), APK extract, shell run, terminal start, terminal signal/kill/cancel, Python run/exec, Node run/exec/debug start, Python/Node package install/remove, Node debugger attach/request and DAP attach/request, all mutating Git operations incl. fetch/pull/push, checkpoint restore/delete, skill install/remove, MCP connect/stdio/tool call, SQLite create/write, language-server start, project-memory save, web crawl, background task create, OpenCode run, **batch edit, rename (new)**, **browser upload / DevTools (new)**. No duplicate dialogs were added to operations that already had one. Audit log records action name + decision only; no `Log.*` call carries credentials or request bodies.

**Intentionally left without a dialog — owner decision needed (`ACCEPTED`):**
- `/term/stop`, `/term/close` — end a session the app started; gating would prompt on every terminal-tab close. Note `/term/kill` *is* gated, so stop is a softer path to the same effect.
- `/term/write` — input to a terminal whose start was already approved (approval of the shell covers it).
- `/task/cancel`, `/runtime/node/debug/disconnect`, `/browser/close` — only stop/close things the app opened.
- Browser `open/click/type/eval/read/...` — core agent-browser automation; per-action dialogs would break it. `eval` runs page-scoped JS.
- Read-only routes (`/fs/read|list|search|stat`, `/git/status|diff|log`, `/index/*` queries, `/lsp/*` queries) are not gated by design.

## Changed files
- `app/src/main/java/com/codespace/android/MainActivity.kt` — modified (above)
- `app/src/main/java/com/codespace/android/WorkspaceTransaction.java` — new
- `app/src/main/java/com/codespace/android/WorkspaceRenamePlanner.java` — new
- `codespace-core-3.18.4/tests/antigem-phase26-native-permission.test.js` — new
- `codespace-core-3.18.4/tests/java/WorkspaceTransactionHarness.java` — new
- `codespace-core-3.18.4/tests/fixtures/phase26-ui-hashes.json` — new (UI fixture)
- `codespace-core-3.18.4/tests/antigem-phase25-saf-safety.test.js` — updated
- `ANTIGEM-PHASE26-IMPLEMENTATION-REPORT.md`, `ANTIGEM-PHASE26-TEST-REPORT.md` — new

No UI, web bundle, resources, manifest or `build.gradle` changes (verified by hash fixture). No APK was produced.

## Remaining limitations
Kotlin never compiled; Android dialog, SAF writes, UI-thread denial and the 30 s latch were never exercised on a device; permission-mode compatibility verified statically only; accepted-risk list above; GPL-archive/ARM64 tests in the existing suite fail in this environment (pre-existing).
