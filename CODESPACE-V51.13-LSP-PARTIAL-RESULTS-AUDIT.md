# CodeSpace v51.13 — LSP Partial Results Audit

**Release:** `3.19.1-android-v51.13`  
**Android versionCode:** `31883`  
**Base:** v51.12 LSP Cancellation and Progress  
**Scope:** Bounded Language Server Protocol partial-result support for completion, references, and document symbols.

## Summary

This update adds partial-result collection for three existing language-server request routes. It uses the existing LSP JSON-RPC reader, message pump, request correlator, and Android local API. It does not introduce a second LSP process manager, a second message pump, or a new protocol library.

The browser-side collector is implemented in `codespace-core-3.18.4/src-js/24-lsp-partial-results.js`; the client routing and UI integration are in `24-vscode-marketplace.js`; Android request-token validation and route plumbing are in `app/src/main/java/com/codespace/android/MainActivity.kt`.

## What changed

### 1. Bounded collector

`window.CodeSpaceLspPartialResults` creates and tracks collectors using a token scoped to the language-server session. It validates session IDs, token types, and CodeSpace-generated request IDs. It rejects malformed payloads and stops accepting data once a collector reaches a configured bound.

| Bound | Limit |
|---|---:|
| Active collectors globally | 8 |
| Chunks per request | 64 |
| Items per request | 2,000 |
| Serialized chunk bytes per request | 512 KiB |
| Collector idle lifetime | 5 minutes |
| Server progress token bound | 120 characters or signed 32-bit integer |

The collector releases state on completion, session cleanup, or stale-entry pruning. When an over-limit event occurs after request correlation is known, it requests cancellation through the existing native LSP cancellation endpoint.

### 2. Request routes

The existing Android routes now attach a validated `partialResultToken` for:

- `/lsp/completion`
- `/lsp/references`
- `/lsp/document-symbols`

Native token validation is performed before the token is passed into the relevant LSP request parameters. No new filesystem, process, or permission endpoint was added.

### 3. Protocol shapes

Completion uses the LSP completion partial-result shape: an initial `CompletionList` envelope may carry metadata and its first `items` array; subsequent chunks are `CompletionItem[]`. For references and document symbols, chunks must be arrays. A completion envelope on another request type, or a malformed later completion chunk, is rejected.

The client appends chunks in receive order. If partial chunks have been sent, a non-empty final result payload is treated as a protocol violation rather than appended a second time. For `RequestCancelled`, already received chunks may be shown as incomplete. Other errors discard accumulated partial chunks. A request that times out without a final response can show already received chunks as incomplete, not as a completed result.

### 4. Message ordering and process exit

The native host makes a final JSON-RPC response available for response polling and also queues it in the inbound message stream. The previous independent polling paths could allow the response to be observed before earlier `$/progress` notifications were consumed.

A bounded per-session processed-response marker set (maximum 128 IDs) now lets a partial-result request wait until the ordered UI pump has processed its corresponding response. The wait is bounded; if the pump does not reach the response in time, the partial result is marked incomplete. The marker is removed when consumed and session state is cleared on cleanup.

The message pump now drains all messages already included in its final read batch before reacting to `running=false`. This preserves queued partial notifications that precede a process-exit response.

### 5. UI integration

- Completion suggestions refresh incrementally with throttling and a bounded display count.
- Completion application checks the current document/cursor state to avoid applying a stale result.
- References and document-symbol views display bounded partial counts and bounded final rows.
- Deep document-symbol trees are flattened only to a bounded depth.
- Truncated, malformed, cancelled, and timed-out results are not presented as complete results.

## Latest-version and compatibility check

At the time of this update, the official Language Server Protocol site identifies **3.18** as the latest stable specification. The `vscode-languageserver-protocol` npm package release checked for this update is **3.18.7**.

References:

- https://microsoft.github.io/language-server-protocol/
- https://github.com/microsoft/language-server-protocol/blob/gh-pages/_specifications/lsp/3.18/specification.md
- https://www.npmjs.com/package/vscode-languageserver-protocol

CodeSpace's Android LSP transport and host are implemented in native Kotlin and use the existing JSON-RPC implementation. The npm package was therefore not added: introducing a Node protocol library into the native Android host would duplicate functionality without making this implementation more current or compatible. The implementation follows the stable 3.18 partial-result semantics and does not claim support for the 3.19 draft.

## Second review

A separate review checked:

- response polling versus ordered `$ /progress` queue processing;
- processing of already-queued messages when a server exits;
- session-scoped token isolation;
- malformed and over-limit chunks;
- completion envelope versus array-only partial payload shapes;
- duplicate final result handling after partial chunks;
- cancellation and incomplete-result handling;
- collector, response-marker, and session cleanup;
- module load order and generated Android bundle synchronization;
- reuse of the current LSP request, cancellation, and message-pump paths.

The final repository verifier sweep and focused test set passed after the integration fixes. No duplicate process manager or second LSP notification router was introduced.

## Verification performed

| Check | Result |
|---|---:|
| Focused Node regression suite | 120 passed, 0 failed, 0 skipped |
| Root `verify-*.cjs` verifiers | 50/50 passed |
| New partial-results source verifier | 22/22 passed (included in root verifier sweep) |
| Manifest JavaScript syntax checks | 35/35 passed |
| Desktop/Android generated `app.js` parity | Byte-identical |
| Generated bundle size | 1,085,996 bytes each |
| Generated bundle SHA-256 | `3ab2f224fcb90ea07bc5ae9fc70f584a2a1d9c7875fd88048ad75e102efcfaa2` |
| Phase 26 native permission/workspace regression tests | Passed within the 120-test suite |

## Limitations and remaining work

- No full Android Gradle build, APK build, Android SDK compile, or physical-device test was performed in this environment.
- No live third-party language-server interoperability test was performed. The process-level and protocol regression checks do not prove behavior against every server implementation.
- The full project-wide Node test suite was not run to completion; the reported 120-test focused suite is the exact completed test set.
- The bundle builder reported that xterm.js assets were not bundled because the npm dependencies were unavailable. The existing inline terminal fallback remains; this update does not claim to restore the full xterm renderer.
- Existing message-pump behavior still exits after three consecutive bridge-read errors. If the native process remains alive, the pump may need a later self-healing/restart improvement; this was identified but intentionally not folded into the partial-results feature.

**Conclusion:** v51.13 adds bounded partial-result support for completion, references, and document symbols with ordering safeguards and explicit incomplete-result handling. Validation is source-level and automated; APK and device validation remain outstanding.
