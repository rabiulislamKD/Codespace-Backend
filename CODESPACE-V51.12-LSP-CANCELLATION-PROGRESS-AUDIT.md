# CodeSpace v51.12 — LSP cancellation and work-done progress audit

## Release metadata

- Android `versionCode`: `31882`
- Android `versionName`: `3.19.1-android-v51.12`
- Base source: v51.11 LSP capability-negotiation package
- Scope: native LSP request tracking/cancellation, server-created work-done progress UI, regression coverage, and regenerated Android/desktop web assets

## Findings in the base source

The v51.11 client had no native pending-request cancellation API and no work-done progress UI. A UI request that timed out stopped waiting but could leave server computation running. The client did not advertise work-done progress, so server-created progress could not be displayed. The implementation also needed to preserve the LSP rule that a cancelled request still receives a JSON-RPC response from the server, while not retaining that abandoned response in the normal client result map.

## Changes

### Request cancellation

- Native `request()` registers each generated request ID before writing the JSON-RPC request, preventing a fast response from arriving before registration.
- The editor's shared wait helper calls the native `/lsp/cancel` route when its request deadline expires.
- The native host emits the standard `$/cancelRequest` notification with the original string request ID.
- Native response correlation removes an ID from the pending set. When its cancellation tombstone exists, the server's required late JSON-RPC response is discarded from the ordinary response map.
- A response that completed just before the timeout/cancel race is returned to the caller instead of being lost.
- Pending plus uncollected responses are bounded at 100. Cancelled-request tombstones are capped at 100 and expire after ten minutes. If the tombstone limit is exhausted, the session is stopped safely instead of silently losing correlation state.
- A failed cancellation-notification write retains its tombstone: the write may have failed after the peer received request bytes, so a later response must still be discarded.
- Session shutdown clears pending, cancelled and uncollected response state.

### Server-created work-done progress

- The initialize response advertises `window.workDoneProgress` because a real in-app UI now exists.
- `window/workDoneProgress/create` accepts only bounded string or signed 32-bit integer tokens, rejects duplicates, and caps active tokens at 32 per session.
- `$/progress` handles `begin`, `report` and `end` events.
- The panel bounds displayed tasks, text and percentages; uses `textContent` rather than HTML insertion; and shows Cancel only while the server marks the work as cancellable.
- The Cancel action sends `window/workDoneProgress/cancel` with the original token.
- Inactive progress is pruned after 15 minutes, including when the server sends no further updates. Session cleanup removes that session's progress state.
- Partial-result progress is not implemented or advertised by this UI.

### Bundle and repository maintenance

- Rebuilt the desktop and Android web bundles from the existing 33-module manifest.
- Refreshed the Phase 26 UI hash fixture for the four changed canonical/generated JavaScript paths and recorded v51.12 lineage.
- Updated the older crash-recovery test harness to provide the now-required progress state during session cleanup.
- Updated the queue-integrity verifier to check the named response limit and interpolated diagnostic rather than hard-coding the old literal value.
- Reused the existing Kotlin LSP host, JSON-RPC framing, session supervisor and local bridge. No duplicate process manager or protocol library was introduced.

## Second review

The second review examined these races and limits:

1. A response arrives before request registration: registration now occurs before the request is written.
2. A response completes between the UI timeout and native cancellation: the native cancel route returns the completed payload.
3. A cancelled request later receives the protocol-required response: the cancellation tombstone prevents the late result entering the normal response map.
4. Cancellation notification writing fails: the tombstone remains because a partial write may already have reached the server.
5. Progress tokens are repeated, malformed or excessive: token validation, duplicate rejection and per-session cap apply.
6. A progress task never receives an `end` notification: idle state expires and the panel is rerendered even without another server message.
7. Session shutdown or crash: progress and native request state are cleaned up by their existing session cleanup paths.

The cancellation and progress mechanisms are separate by protocol design: `$/cancelRequest` targets a JSON-RPC request ID, whereas `window/workDoneProgress/cancel` targets a server-created progress token.

## Verification performed

| Check | Result |
|---|---:|
| Focused LSP engine + integration tests | 35 passed, 0 failed |
| Phase 26 native-permission regression tests | 67 passed, 0 failed |
| New cancellation/progress source verifier | 18/18 passed |
| All repository `verify-*.cjs` checks | 49/49 passed |
| Kotlin host compile with temporary Android/JSON stubs | Passed; warnings only |
| JVM child-process LSP harness | 5/5 checks passed |
| JavaScript syntax checks for changed UI and tests | Passed |
| Desktop and Android generated bundle parity | Byte-identical; 1,074,185 bytes each |
| Phase 26 UI fixture hashes | Refreshed and consistent |

The JVM harness launched a fake language-server process and exercised initialize, a response that completed before cancellation, cancellation of a pending request, disposal of its late response, and graceful shutdown. This verifies the native process/correlation path on the host JVM; it is not an Android-device test.

## Latest-version and compatibility check

- The official Language Server Protocol site identifies specification 3.18 as the latest specification.
- The current npm `vscode-languageserver-protocol` package result is 3.18.7; the current `vscode-languageclient` package result is 12.0.0.
- CodeSpace's Android language-server host is a native Kotlin implementation using its existing JSON-RPC framing and session supervisor. These Node packages are not required by this native path, so no package was added or upgraded merely to chase a newer version.

## Limitations not verified in this environment

- No Android Gradle build or APK build was performed.
- No physical Android device or real third-party language server was used.
- The Kotlin host compile used temporary stubs rather than the Android SDK.
- The full project-wide Node test suite was not run to completion; the focused suites and all 49 repository verifiers above were completed.
- The bundle build reports xterm.js dependencies are absent. CodeSpace retains its existing inline terminal fallback; this LSP change does not attempt to add or upgrade terminal dependencies.
