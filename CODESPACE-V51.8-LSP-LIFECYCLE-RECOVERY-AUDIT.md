# CodeSpace v51.8 — LSP lifecycle recovery audit

## Base and release
- Base: `CodeSpace-Android-LSP-Queue-Integrity-v51.7.zip`.
- Android version: `3.19.1-android-v51.8`.
- Android versionCode: `31878`.
- Scope: prevent duplicate language-server process startup when concurrent editor events request the same language; make failed initialization retryable.

## Finding
`androidLspEnsureSession()` previously performed `/lsp/list` and `/lsp/autostart` independently for every caller. Multiple editor events could both observe no running server and start separate processes before either was visible in the list. Initialization deduplication was keyed by the newly-created session ID, so it did not prevent this race.

## Change
- Added one in-flight promise map keyed by normalized language ID.
- Concurrent callers for the same normalized language share the same list/start/initialize operation and receive the same session.
- The flight is removed in `finally`, on both success and failure.
- Existing per-session initialization tracking, native start/stop endpoints, process supervision, message pump, and approvals are reused. No second process manager or duplicate native route was added.
- If initialization fails, the existing behavior removes the failed session's initialization entry, stops that session, and propagates the failure; the new flight guard then clears, allowing a later call to try a fresh session.
- Canonical JS source was rebuilt into desktop and Android bundles and the Android module copy was synchronized.

## Independent second review
- Reviewed the exact diff against v51.7; only the ensure-session lifecycle block changed in the canonical module.
- Confirmed normalization occurs before map lookup, so whitespace/case variants share one flight.
- Confirmed the flight is registered before the first awaited operation can complete, preventing a second caller from racing the initial list/start call.
- Confirmed cleanup is identity-checked in `finally`, so an older completion cannot delete a newer flight.
- Confirmed failed initialization stops the failed process and does not leave a rejected promise cached.
- Confirmed desktop/Android `app.js` bundles are byte-identical and the canonical module matches the Android module copy.
- No new dependency was introduced. The official LSP specification currently identifies version 3.18 as latest; this lifecycle change does not claim complete 3.18 feature coverage.

## Tests executed
- LSP workspace edit regression suite: 32 passed, 0 failed.
- New lifecycle single-flight/retry test: 7 assertions passed. It exercises three concurrent callers, one process start, one initialize, one pump, flight cleanup, failed initialization stop, and successful retry with a fresh session.
- Root `verify-*.cjs` checks: 45 passed, 0 failed.
- JavaScript syntax checks: canonical module, Android module, desktop bundle, and Android bundle passed.
- Bundle parity: desktop and Android `app.js` identical; canonical module and Android module identical.
- ZIP integrity checked after packaging.

## Not validated
- No Gradle/Kotlin compilation, APK build, Android device test, or live language-server stress test was run.
- This change prevents duplicate concurrent starts in the current WebView runtime. It does not add automatic crash-loop restart policy, restart-count throttling, full LSP 3.18 feature support, or SAF-workspace language-server support.
- Baseline LSP dependencies are installed from the npm registry by the existing setup flow; no dependency versions were changed in this lifecycle-only update.
