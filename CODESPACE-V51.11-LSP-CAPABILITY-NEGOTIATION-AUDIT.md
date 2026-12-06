# CodeSpace v51.11 — LSP Capability Negotiation Audit

**Release:** `3.19.1-android-v51.11`  
**Android versionCode:** `31881`  
**Base source:** `CodeSpace-Android-LSP-Graceful-Shutdown-v51.10.zip`  
**Scope:** LSP client initialization capabilities and server-to-client request handling.

## Summary

The Android language-server client previously advertised several capabilities that were broader than the current editor UI and bridge behavior. This update narrows those claims, handles unsupported dynamic-registration requests explicitly, and declares the position encoding that the existing Kotlin/JavaScript edit engine actually uses.

No new LSP process manager, JSON-RPC implementation, npm runtime dependency, or external Android dependency was introduced.

## Changes

### 1. Capability declarations now match implemented behavior

- Hover content format is `plaintext`; the hover panel does not promise Markdown rendering.
- Completion snippets remain disabled (`snippetSupport: false`). Completion documentation is displayed as bounded plain text in the existing completion item tooltip.
- Diagnostics no longer advertise `relatedInformation`, which the current diagnostics panel does not render.
- `workspace.configuration` is no longer advertised because the bridge does not provide real settings; its defensive fallback still returns one empty object per requested item if a server asks anyway.
- Generic `workspace.fileOperations` notifications (`didCreate`, `didRename`, `didDelete`) are no longer advertised. The client does not consistently forward all user-originated filesystem events. LSP resource operations supported through the existing workspace-edit approval path remain advertised.
- `workspace.applyEdit`, `workspace.workspaceFolders`, `workspaceEdit.documentChanges`, and the supported `create`, `rename`, and `delete` resource operations remain advertised.
- Text synchronization continues to advertise the implemented open/change/save/close behavior.

### 2. Position encoding

The client explicitly sends `general.positionEncodings: ["utf-16"]`. Both JavaScript string offsets and Kotlin/JVM string indices are UTF-16 code units, and the existing workspace-edit engine's regression tests cover astral Unicode characters using UTF-16 positions.

### 3. Unsupported dynamic registration is no longer acknowledged as success

The client declares dynamic text-document synchronization registration disabled. Incoming `client/registerCapability` and `client/unregisterCapability` requests now receive JSON-RPC method-not-found (`-32601`) instead of a false successful `null` result. `window/workDoneProgress/create` is also rejected because no work-done progress UI is advertised or implemented.

The existing `window/showMessageRequest` and refresh no-op responses remain `null`; this is intentional because those requests do not produce a UI/action result in the current client.

### 4. Version and bundles

- Android app metadata updated to `versionCode 31881`, `versionName 3.19.1-android-v51.11`.
- Desktop and Android browser bundles rebuilt from the 33-module manifest.
- Both generated `app.js` files are byte-identical (SHA-256 `dbc1d13c24ec28d75aa020857450057f8f69d1d31a1f913ac7ca993dae50ce75`).
- Build synchronized 34 source assets.
- Build tool reported that xterm.js dependencies are absent, so the pre-existing inline terminal fallback remains in use. This update does not alter terminal behavior.

## Latest-version and compatibility review

At the time of this update, the published Language Server Protocol specification is 3.18, and the latest `vscode-languageserver-protocol` npm package release found during the check is 3.18.7. The Android LSP host is a native Kotlin implementation that uses the project's existing JSON-RPC framing and process bridge; the npm protocol package is not a compatible runtime dependency for this native path. No Node package was added or upgraded merely to claim a newer version. The protocol behavior was aligned to the current 3.18 capability model while retaining the existing native implementation.

## Verification performed

- Focused LSP/workspace-edit plus Phase 16/26 regression run: **107 tests total; 106 passed, 0 failed, 1 Android-runtime-only test skipped**.
- All root repository verifiers: **48/48 passed** (rerun after rebuilding bundles).
- Capability negotiation verifier: **13/13 passed**.
- Existing LSP client verifier: **18/18 passed**.
- Workspace edit verifier: **28/28 passed**.
- Graceful shutdown verifier: **22/22 passed**.
- Crash recovery verifier: **28/28 passed**.
- JavaScript syntax checks: all `src-js/*.js`, the changed regression tests, and all root `verify-*.cjs` passed `node --check`.
- Desktop/Android bundle parity: passed.
- ZIP integrity: verified with `ZipFile.testzip()` after packaging.

## Independent second review

The final review checked that each removed capability maps to an actual unsupported UI/bridge behavior, while supported workspace-edit and text-synchronization paths remain declared. It checked that dynamic registration cannot be mistaken for a successful operation, and that UTF-16 declaration matches the existing indexing model and Unicode regression coverage. It also confirmed that no duplicate process supervisor/protocol package was added, release-specific checks reference v51.11, and generated desktop/Android bundles match.

## Not validated in this environment

- No Android Gradle compilation or APK build was performed: `ANDROID_HOME` is unset and no `android.jar` was available in the inspected SDK locations.
- No physical/emulated Android device validation or live third-party language-server interoperability test was performed.
- These results are source-level and automated regression verification, not proof of runtime interoperability with every LSP server.
