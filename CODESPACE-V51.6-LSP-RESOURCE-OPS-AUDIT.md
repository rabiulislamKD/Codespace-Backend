# CodeSpace v51.6 — LSP Resource-Operation Second Review

**Release:** `3.19.1-android-v51.6` · versionCode `31876`  
**Base:** v51.5 deep-verified source ZIP  
**Scope:** LSP `WorkspaceEdit` resource operations only

## Implementation

The LSP planner now parses a single `CreateFile`, `RenameFile` or `DeleteFile` operation from `documentChanges`. It continues to route text edits through the existing native `WorkspaceTransaction` path. The resource-operation path is deliberately separate and does not introduce another text writer.

Each resource operation requires a CodeSpace review confirmation and a second Android-native approval. Create is routed to `/fs/create`, which is implemented natively as an exclusive create-only operation; it does not route through `/fs/write`. Rename and delete reuse the existing native `/fs/rename` and `/fs/delete` operations with explicit LSP option handling. Standard workspace file-operation notifications are sent to the initiating language server after the filesystem operation succeeds.

## Second-review findings and corrections

1. **Create could not safely reuse `/fs/write`.** That endpoint may open an existing file for truncation. A dedicated create-only route was added. Local storage uses `File.createNewFile()`. SAF uses `DocumentFile.createFile()` after an existence check and then verifies the provider's resulting same-name entries; ambiguous duplicates are removed only when they are the document just created and the operation is refused. SAF does not expose a portable atomic `O_EXCL` primitive, so provider-specific behavior still requires device testing.
2. **Local `File.renameTo()` can replace an existing target in a check-then-act race on some filesystems.** The LSP path now uses `Files.move(source, target)` without `REPLACE_EXISTING`, and handles `FileAlreadyExistsException`. The planner compares exact paths (not case-folded paths), so a legitimate case-only rename remains possible on case-sensitive Android storage. SAF rename still relies on the DocumentFile provider's rename implementation and is limited to the same parent folder.
3. **Recursive local deletion previously ignored the boolean result.** It now requires a successful deletion result and confirms the target no longer exists before reporting success. Non-recursive deletion requires a readable, empty directory. A failed recursive operation can nevertheless be partially destructive; resource deletion is not rollback-transactional.
4. **Capability advertising needed to match the real guarantees.** The client advertises `create`, `rename`, `delete`, and `didCreate`/`didRename`/`didDelete`; failure handling is `textOnlyTransactional`, not a false claim of fully transactional resource operations.
5. **Open-document coherence.** Rename/delete are refused when an affected tab or LSP document is open. The client sends the matching `workspace/did*Files` notification after successful filesystem changes. If the notification fails after commit, the result is reported as applied but unsynchronized, allowing the existing CodeAction flow to withhold its paired command.

## Explicit limits

- Exactly one resource operation per `WorkspaceEdit`.
- Mixed text/resource edits and multiple resource operations are rejected.
- `overwrite: true` is rejected; destinations are never intentionally replaced.
- Affected files must be closed before rename/delete.
- SAF rename is supported only within the same parent folder and depends on provider support. SAF create behavior is provider-dependent and duplicate-name ambiguity causes a refusal.
- Recursive deletion cannot guarantee rollback if a provider/filesystem fails partway through.
- Server-to-client `workspace/executeCommand` remains unsupported.

## Verification

- Focused LSP tests: **32/32 passed**.
- Dedicated LSP source verifier: **28/28 passed**. All **43/43 root-level `verify-*.cjs` scripts** completed with zero failures (**828/828 checks counted**).
- Bundle generation: 33 ordered browser modules assembled into identical desktop and Android `app.js` bundles; 34 source assets synchronized. All 8 changed source/generated JavaScript files passed `node --check`; the Phase 26 native-permission/hash suite passed **67/67**.
- xterm.js vendor assets were not bundled because package dependencies are absent; CodeSpace retains its inline terminal fallback.
- The complete `node --test tests/*.test.js` invocation exceeded the 180-second command limit after reporting test 541 and emitted no final TAP summary; no complete-suite pass/fail total is claimed. Android Gradle compilation/APK build, installed-device testing, SAF provider testing and a live language-server integration test have not been performed in this environment.

**Conclusion:** v51.6 is source-tested, not device-certified. The constrained operations are wired through existing native filesystem handlers and approval policy; the documented SAF and non-transactional deletion limits must be verified on the user's Android installation before describing the feature as device-proven.
