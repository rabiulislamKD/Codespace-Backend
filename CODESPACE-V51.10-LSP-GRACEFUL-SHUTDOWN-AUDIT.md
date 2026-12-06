# CodeSpace v51.10 — LSP graceful shutdown audit

Date: 2026-12-05  
Base: CodeSpace v51.9 LSP Crash Recovery  
Android version: `3.19.1-android-v51.10`  
Android versionCode: `31880`

## Scope

This update improves shutdown of the existing Android stdio language-server host. It does not add another process manager, a second JSON-RPC framing implementation, or a new package dependency.

## Findings and changes

1. **The previous stop path terminated the child without the LSP lifecycle handshake.** For sessions that successfully completed initialization, `stopSession()` now sends a JSON-RPC `shutdown` request with a unique request ID, waits up to 700 ms for the matching response, and only then sends the `exit` notification. It closes stdin and waits up to 600 ms for process exit.
2. **An absent shutdown response must not be followed by an out-of-order `exit`.** If the response does not arrive, the host skips `exit` and applies bounded fallback cleanup: close stdin, request normal process termination, wait up to 250 ms, then force-kill and wait again if needed.
3. **A server that never finished initialization must not receive the initialized-session handshake.** Such a session skips `shutdown`/`exit` and uses bounded stream closure and termination instead.
4. **Normal editor messages must not race with shutdown.** The native host sets `stopping`, serializes stop operations with a per-session lock, and rejects ordinary outgoing messages after shutdown begins. The internal shutdown/exit writer remains available to the stop routine.
5. **A history row must not block all future restarts.** `/lsp/status` reports `processAlive` separately from `stopping`. The browser-side ensure path blocks a replacement only for a same-language session with `stopping === true` and `processAlive === true`. A stopped historical record may be followed by a new session.
6. **Activity teardown must stay bounded with multiple servers.** `stopAll()` reuses the existing session manager, stops the at-most-four active children concurrently, and applies a shared 1.2-second wait budget before final force cleanup.
7. **An inherited Kotlin source syntax defect was corrected.** A protocol-error newline append used an invalid multi-character Kotlin `Char` literal. It is now a valid `append('\n')` call.

## Compatibility and latest-version review

- The official Language Server Protocol site currently identifies **LSP 3.18** as the latest specification. The 3.18 specification describes lifecycle management as client-managed. This change implements the established `shutdown` response then `exit` ordering; it does not claim that CodeSpace implements every LSP 3.18 capability. See the official specification: https://github.com/microsoft/language-server-protocol/blob/gh-pages/_specifications/lsp/3.18/specification.md
- The current npm release of `vscode-languageserver-protocol` was checked as **3.18.4**. CodeSpace's native Android host does not depend on that Node package: it uses its existing Kotlin host, JSON objects, Java process streams, and JSON-RPC framing. Adding the npm package here would not replace the native process lifecycle and would duplicate a protocol layer without making it callable from the Android host. Therefore no dependency was added or blindly upgraded.
- Existing Android app versioning is updated to versionCode `31880` and versionName `3.19.1-android-v51.10`.

## Source verification performed

- Focused Node test command covering LSP workspace-edit engine/integration, Phase 16 acceptance and Phase 26 native permission tests: **106 total, 105 passed, 0 failed, 1 skipped**. The skipped case is Android-runtime/device-only.
- Root source verifiers: **47/47 passed**, 0 failures, 0 timeouts.
- Specific static checks: graceful-shutdown verifier **22/22**; crash-recovery verifier **28/28**; lifecycle-recovery verifier **12/12**; queue-safety verifier **5/5**; LSP host verifier **25/25**.
- JavaScript syntax check for the changed marketplace/LSP client module: passed.
- Kotlin host compilation using `kotlinc` and minimal temporary stubs for Android `Process` and `org.json`: passed. This verifies Kotlin syntax/type flow against those stubs only; it is not an Android Gradle build and does not validate the actual Android SDK APIs.
- Desktop and Android browser bundles were rebuilt from the 33-module manifest. The two generated `app.js` bundles are byte-for-byte identical (SHA-256 `1604ea7d29e91d5eb18a2f2fc1526dcf82ee7911ac48d92b6cb8854fcf53a041`). The 34 individual Android source assets were synchronized.
- ZIP integrity is to be checked after packaging.

## Limitations and unverified behavior

- No full Android Gradle compile or APK build was performed; the Android SDK/`android.jar` is unavailable in this environment.
- No physical-device or emulator test, and no live language-server shutdown/exit integration or crash stress test, was performed. Graceful shutdown behavior is covered by source verifiers and code inspection but still needs runtime verification on the Android device.
- The focused test group includes one intentionally skipped Android-runtime-only test. The full repository-wide Node test suite was not treated as passed; its earlier invocation timed out before producing a final complete summary.
- The bundle builder reported that xterm.js packages are absent from `codespace-core-3.18.4/node_modules`; the existing inline terminal fallback remains. This LSP update does not alter terminal rendering.

## Second-review conclusions

- Shutdown request IDs use the existing monotonic request counter and are matched against the existing native response map.
- The reader path stores JSON-RPC responses before waking queue waiters; the shutdown waiter reads that correlated response independently of the browser pump consuming the mirrored inbound message.
- `exit` is sent only after a matching shutdown response. Timeout/error paths use bounded process cleanup instead.
- The intentional-stop flag is only set when the process was alive at stop entry, preserving unexpected-exit classification for already-dead processes.
- The browser blocks restart only while the old same-language process is both stopping and alive; the completed-stop history race has a regression check.
- Existing queue bounds, reader executor, session cap, startup single-flight guard and crash-recovery budget remain in use. No second process supervisor or duplicate response queue was added.

**Assessment:** Source-level v51.10 changes and automated checks pass. Device-level graceful shutdown is not yet verified; users should regard runtime behavior as pending Android validation.
