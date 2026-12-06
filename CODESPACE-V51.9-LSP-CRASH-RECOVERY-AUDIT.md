# CodeSpace v51.9 — bounded LSP crash recovery audit

## Base and release
- Base package: `CodeSpace-Android-LSP-Lifecycle-Recovery-v51.8.zip`.
- Base SHA-256: `b5c2c9dd0adcce385e898a3529a992cce1dcea73198b3e4a84b1a8860ca67929`.
- Android version: `3.19.1-android-v51.9`.
- Android versionCode: `31879`.
- Scope: distinguish intentional LSP shutdown from crashes and prevent repeated failed starts from creating an unbounded restart loop.

## Findings in v51.8
- The JS message pump ended when `/lsp/read` reported a stopped process, but it did not distinguish a requested stop from an unexpected exit.
- The next editor event could call `/lsp/autostart` immediately, with no retry budget or delay.
- An initialization failure occurred before the message pump started, so pump-only crash detection would miss repeated early failures.
- Per-session frontend document/init caches could remain after a child process exited.

## Implementation
### Native process host
- Added `Session.stopRequested`, an atomic flag set before `stop()` closes stdin and destroys the child.
- Added `stopRequested` to `/lsp/status` and `/lsp/list` session status.
- Unexpected process exits and protocol-session failures leave the flag false; explicit `/lsp/stop` and `stopAll()` mark it true.
- Reused the current `AndroidLanguageServerHost`, its existing session registry, and existing status/list/stop routes. No duplicate process manager or endpoint was added.

### Existing WebView LSP client
- Added a bounded per-language retry governor: three restart attempts in a rolling ten-minute window.
- Backoff is 1 second, 5 seconds, then 15 seconds. A fourth attempt is held until an earlier attempt expires from the rolling window.
- A server that stays alive for 60 seconds clears its accumulated recovery budget.
- Initialization failures are recorded explicitly before the existing stop path, because they happen before the message pump is running.
- An unexpected pump termination is recorded only after native status confirms the process is stopped and not intentionally stopped.
- The ensure-session path also inspects the newest native session row. This closes the race where another editor event arrives before the pump's final status check.
- A delayed pump completion from an older session cannot overwrite recovery state for a newer session of the same language.
- Dead-session initialization, open-document, document-version and document-snapshot cache entries are removed. Live-session caches remain intact after a transient bridge-read failure.
- Restart is demand-driven: a later editor action after cooldown requests the existing native start approval. There is no unattended background restart loop. An editor action during cooldown reports the wait and does not start a process.

## Dependency/version policy
- No external dependency or language-server package was added or upgraded in this lifecycle-only change.
- The implementation uses the app's existing Kotlin/Java process host and JS LSP client; no extra runtime library is required.
- Desktop and Android web bundles were regenerated from the existing canonical source module. No dependency-version claim is made for the separately installed baseline language-server packages.

## Independent second review
- Checked that `stopRequested` is set before process destruction, so the pump can reliably distinguish explicit stop from child exit.
- Checked that initialization failures are recorded before calling the current `/lsp/stop`, so the stop-intent flag does not erase the failed-start history.
- Checked that the retry-attempt timestamp is recorded only after `/lsp/autostart` returns a real session, and that concurrent same-language requests remain coalesced by the v51.8 single-flight guard.
- Checked that a 60-second stable pump clears the language's retry budget; the map is capped at 32 language entries.
- Checked the latest native session selection and late-pump guard, including a newer intentionally stopped session.
- Checked cleanup removes only keys with the ended session ID prefix; a transient bridge read failure with a still-running native process keeps its document caches.
- Confirmed canonical source and Android module copy are byte-identical; generated desktop and Android `app.js` bundles are byte-identical.
- Updated the Phase 16 release assertion and Phase 26 UI hash baseline to account for the new v51.9 release metadata and the intentional LSP client/bundle changes.

## Tests and verification executed
- LSP workspace-edit engine + integration tests: 32 passed, 0 failed.
- Phase 16 + Phase 26 regression tests: 74 total, 73 passed, 0 failed, 1 Android-device-only skip.
- Focused combined test run: 106 total, 105 passed, 0 failed, 1 skipped.
- LSP single-flight/init-failure cooldown regression: 8/8 assertions passed.
- New LSP crash-recovery verifier: 28/28 checks passed.
- Existing LSP queue-integrity verifier: 5/5 checks passed.
- All root `verify-*.cjs` verifiers: 46/46 passed, including the Kotlin workspace-search behavior harness (10/10).
- JavaScript syntax checks passed for the canonical module, Android copy, desktop bundle and Android bundle.
- Desktop/Android module and bundle parity checks passed.
- ZIP integrity was checked after packaging.

## Not validated / remaining limits
- The complete `node --test tests/*.test.js` run did not finish within the available execution window; its log reached test 540 without a final summary. It initially exposed two stale historical assertions; those were corrected and their Phase 16/26 test files were rerun successfully. The full suite is not claimed as passed.
- No Gradle/Kotlin Android app build, APK build, Android device run, live language-server crash stress test, or SAF-workspace LSP test was performed.
- A user/editor action is required after cooldown, and the existing native approval still applies. This is intentionally not an unattended retry service.
