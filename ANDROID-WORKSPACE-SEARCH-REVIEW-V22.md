# Android workspace search — v22 review and repair

## Review of v21

The v21 limits were not fully enforced by the implementation:

1. The 16 MiB aggregate guard used `DocumentFile.length()` before opening a file. SAF providers can return unknown or stale lengths, so the limit was not tied to actual stream bytes.
2. If a provider stream failed after returning some data, the exception path discarded the partial buffer. Those already-read bytes were not charged against the aggregate budget.
3. Reaching the 256 KiB file read boundary could silently return partial content without reliably marking the result incomplete.
4. The 300-file cap did not bound empty-directory traversal or total directory entries.
5. `DocumentFile.listFiles()` materialized all children of a folder before the file/entry caps could stop traversal.
6. The v21 verifier only matched source-code patterns. It did not execute the search algorithm or its byte-limit behavior.

## v22 changes

- Extracted the search algorithm and limits into `WorkspaceContentSearch.kt`, independent of Android classes so the real Kotlin algorithm can be executed in local behavioral tests.
- Enforces budgets using bytes actually returned by `InputStream.read`, not provider-reported file lengths.
- Charges partial bytes to the aggregate budget even when a provider stream subsequently throws.
- Marks per-file or aggregate boundary reads as truncated instead of silently treating partial content as complete. It does not read a probe byte beyond the configured caps.
- Adds a 500-directory cap and a 3,000-entry cap in addition to 300 files, depth 20, result cap 200, 256 KiB per file, and 16 MiB aggregate bytes.
- Replaces eager `DocumentFile.listFiles()` traversal with a `DocumentsContract` child-document cursor. The visitor can stop the cursor as soon as a traversal limit is reached; document streams are opened lazily only for candidate files.
- Preserves SAF directory detection when adapting the root node: AndroidX `DocumentFile.getType()` normalizes directory MIME types to `null`, so the adapter restores `MIME_TYPE_DIR` from `DocumentFile.isDirectory()` and refuses to treat MIME-less rows as files.
- Exposes `bytesScanned`, `filesScanned`, `directoriesScanned`, `entriesVisited`, and `truncated` in the existing search response while preserving the `matches` field.
- Adds executable Kotlin behavior tests for the search engine and a simulated SAF cursor/content-resolver adapter.

## Verification

Run:

```sh
node verify-android-workspace-search-bounds.cjs
node verify-android-workspace-search-behavior.cjs
```

The behavior runner compiles `WorkspaceContentSearch.kt` and `SafWorkspaceSearchNode.kt` with `kotlinc`, using test-only Android API stubs for the SAF adapter, then executes the tests on the JVM. This exercises the actual Kotlin search algorithm and adapter logic, but the stubs do not replace an Android SDK build or real-provider/device test.

## Remaining limitations

- SAF providers control the cost of creating the cursor and may do work internally before returning its first row; the app can stop row iteration but cannot bound provider-internal query cost.
- Some providers may omit required `DocumentsContract.Document` columns or fail child-document queries. Those cases return partial results with `truncated=true`; they should be checked on target Android file providers.
- No Android Gradle/Kotlin Android build, APK build, device test, or measured performance benchmark was possible in this environment because this source tree has no Gradle wrapper and no installed Gradle/Android SDK.
