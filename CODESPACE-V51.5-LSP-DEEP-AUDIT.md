# CodeSpace v51.5 — LSP Workspace Edit Deep Audit

**Audit date:** 2026-12-05  
**Baseline inspected:** uploaded `CodeSpace-Android-LSP-Workspace-Edit-v51.4.zip`  
**Audited release source:** `3.19.1-android-v51.5`, `versionCode 31875`

## Executive result

The concern about v51.4 was justified. The v51.4 implementation had real integration defects that its earlier tests did not catch. The corrected v51.5 source fixes those defects and adds regression coverage. It also reuses CodeSpace's existing native filesystem transaction system; it does not add a second writer or a duplicate rename engine.

**Verdict:** source-level implementation and regression tests pass. This is **not an Android APK or device-certified result** because Gradle/Android SDK are not available in this environment and no physical-device LSP session was performed.

## Issues found in the actual v51.4 ZIP

### 1. Android Java file URI was rejected

`AndroidLanguageServerHost.documentUri()` uses `java.io.File.toURI().toString()`. On Android/Java this produces the single-slash form `file:/absolute/path/to/file`, not necessarily `file:///absolute/path/...`.

The v51.4 planner's URI regular expression accepted triple-slash file URIs and the explicit localhost authority form but rejected the exact single-slash URI emitted by the Android host. An actual Android language server could therefore return a valid URI for a document that CodeSpace itself had opened, yet the edit planner would reject it before applying the workspace edit.

**v51.5 correction:** accept `file:/...`, `file:///...` and `file://localhost/...`; reject non-local authorities. Decode and inspect raw path segments before WHATWG URL normalization so literal or encoded `.` / `..`, backslashes, malformed escapes and paths outside the current workspace remain rejected.

### 2. Approval preview did not describe the entire transaction

The v51.4 preview showed only a limited subset of affected files and a minimal changed-line excerpt. The native transaction could include more files than the user could meaningfully inspect in the preview.

**v51.5 correction:** list every affected file (the planner enforces a maximum of 50 files) and show bounded per-file diff excerpts. The total preview is capped for responsiveness; if excerpts are truncated, the dialog says so, while the complete affected-file list remains visible. All accepted changed files still go through the same native transaction.

### 3. A valid no-op edit prevented a paired CodeAction command

The v51.4 UI returned `applied:false` when a valid text edit produced no content change. The CodeAction handler then returned early and skipped the associated command.

**v51.5 correction:** a validated no-op edit returns `{ applied: true, unchanged: true }`, so a paired command can continue when no synchronization failure exists.

### 4. Post-commit LSP synchronization could be falsely marked successful

The deeper recheck found that after native file writes committed, the v51.4 client updated its cached document snapshot even when the subsequent LSP `didChange` bridge call failed. That could make a stale server document appear synchronized to later workspace-edit validation.

**v51.5 correction:** update cached document version and snapshot only after a response with a valid version is received. If `didChange` is not confirmed, invalidate the cached version/snapshot and show a warning. The filesystem transaction remains committed, but further LSP workspace edits are blocked until the document is synchronized. A paired CodeAction command is not executed when its preceding edit could not be synchronized.

## Duplicate-feature / architecture review

No duplicate filesystem writer was introduced.

The active paths converge as follows:

- Server `workspace/applyEdit` → `androidLspApplyWorkspaceEdit(...)`
- LSP rename result → `androidLspApplyWorkspaceEdit(...)`
- CodeAction `WorkspaceEdit` → `androidLspApplyWorkspaceEdit(...)`
- That shared function sends one request to the pre-existing `/fs/editbatch` endpoint.
- `MainActivity.localFsEditBatch()` validates the request and calls the pre-existing `WorkspaceTransaction.execute(...)` implementation. That existing engine handles native approval, write verification and reverse-order rollback.

Formatting continues using the same `CodeSpaceLspWorkspaceEdits.applyTextEdits()` UTF-16 edit engine. The LSP planner is declared once in the ordered manifest before the marketplace/LSP client module.

The existing `localIndexRename` is a different, pre-existing plain-text rename/search feature. Its source explicitly documents that it is not language-aware and may affect same-named identifiers in unrelated contexts. v51.5 does not add another plain-text rename implementation or replace this existing tool; LSP rename uses the language server's returned `WorkspaceEdit` through the shared transaction path.

## What is actually supported in v51.5

- `WorkspaceEdit.changes` URI-to-text-edits mapping.
- `WorkspaceEdit.documentChanges` entries of type `TextDocumentEdit`.
- Multi-file text edits, with duplicate document rejection and bounded file/edit counts.
- UTF-16 LSP character positions, CRLF/LF/CR line endings, and ordered non-overlapping edits.
- LSP rename results and server-initiated `workspace/applyEdit` through the shared preview/approval/transaction flow.
- CodeAction edits, including a paired client-to-server `workspace/executeCommand` command after a confirmed edit.
- Exact source-content checks after preview and before native write, so files changed while the preview is open are rejected.
- Native approval and rollback using the existing `WorkspaceTransaction` engine.

## Deliberate limitations — not claimed as complete

- `CreateFile`, `RenameFile` and `DeleteFile` resource operations are rejected. Only text-document edits are accepted.
- Server-to-client `workspace/executeCommand` requests are rejected as unsupported. This is distinct from the client sending a CodeAction's command to the server.
- Only local workspace file URIs are accepted. Remote authorities and paths outside the active workspace are rejected.
- Unsaved editor buffers, unknown/stale document versions, overlapping edits, duplicate document entries, oversized edits and invalid paths are refused.
- The preview diff is bounded. It always lists the affected files, but may omit some detailed line excerpts when the preview budget is reached.
- Language-server packages are not bundled by this change. The feature requires a compatible configured server and the Android host to be running.
- Full provider-specific code-action UX, semantic tokens, broad language coverage and VS Code extension-host parity remain outside this implementation.

## Verification performed

### Node regression suite

All **82** `*.test.js` files in `codespace-core-3.18.4/tests` were executed in bounded groups of five to avoid the environment's long-running aggregate runner limitation:

- **722 tests total**
- **720 passed**
- **0 failed**
- **2 skipped** (device/runtime-only checks)

The two LSP workspace-edit test files passed **24/24**.

### Repository verifiers

All **43** root-level `verify-*.cjs` scripts passed individually. The scripts emitted **822 PASS lines** and no FAIL lines. The dedicated LSP workspace-edit verifier passed **22/22** checks.

### JavaScript and bundle checks

- `node --check`: 33 manifest modules + 1 PWA module + desktop and Android generated bundles = **36 files passed**.
- Canonical source-to-Android copies: **34/34 identical**.
- Desktop and Android generated `app.js`: byte-identical, **1,052,143 bytes** each.
- Bundle build completed from 33 manifest modules and synchronized 34 source assets.
- The existing build script reported that xterm.js dependencies are absent; the app therefore retains the inline terminal fallback in this source bundle.

### Android build/device verification

Not performed. This environment has a JDK but no Gradle executable, no `gradlew` wrapper in the project, and no configured Android SDK (`ANDROID_HOME` / `ANDROID_SDK_ROOT` unset). Therefore no APK was assembled, signed, installed or exercised. No live language server or multi-file rename/code-action scenario was run on the user's phone.

## Changed files relative to the supplied v51.4 ZIP

The v51.5 source changes are limited to the LSP planner/client, generated copies/bundles, release metadata, the Phase 16/26 release/hash baselines, the dedicated LSP integration test/verifier, and this audit/status documentation. No unrelated application service or second filesystem transaction implementation was added.

## Acceptance test still required on Android

After building and installing v51.5 on the device with a configured local language server:

1. Open and save a small JavaScript/TypeScript workspace file so it is synchronized with the server.
2. Trigger a rename whose server response edits at least two files; inspect the full affected-file list and preview, approve it, and confirm both files changed.
3. Repeat with Cancel and verify neither file changes.
4. Trigger a CodeAction that has both a workspace edit and a command; confirm the command runs only after the edit commits and LSP synchronization is acknowledged.
5. Change one target file after the preview opens; confirm the native pre-content check rejects the whole transaction without partial writes.
6. Confirm a Java `file:/...` URI from the Android host is accepted, while traversal and out-of-workspace URIs are rejected.

Until that device acceptance passes, describe v51.5 as **source-tested, not device-certified**.
