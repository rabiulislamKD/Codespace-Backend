# Phase 28 — AI retry lifecycle and Android stream efficiency

## Changes

- Fixed `sleepAbortable()` in `codespace-core-3.18.4/src-js/10-model-adapters.js` to handle pre-aborted signals and remove the abort listener after either normal timeout completion or cancellation. This prevents retry/backoff cycles from retaining one abort listener per completed delay until the parent turn is aborted.
- Increased the Android native HTTP response read buffer in `app/src/main/java/com/codespace/android/MainActivity.kt` from 8 KiB to 32 KiB. This reduces read/Base64/WebView dispatch overhead when providers deliver large amounts of data. Reads are still emitted incrementally; no timer-based batching delay was introduced.
- Updated the no-unsolicited-auto-repair regression test to match the existing 15-second visible-page-only workflow refresh behavior.

## Verification

- Focused test command:
  `node --test tests/model-adapters.test.js tests/android-native-stream.test.js tests/android-native-bridge.test.js tests/copilot-fallback.test.js tests/chat-zai-messages.test.js`
  Result: **37/37 passed**.
- `node --test tests/no-unsolicited-auto-repair.test.js` — **1/1 passed** after correcting its stale interval expectation.
- `node verify-server-hardening.cjs` — **31/31 passed**.
- `node verify-providers.cjs` — **25/25 passed**.
- `node verify-copilot-fallback.cjs` — passed.
- `node verify-chat-zai.cjs` — **6/6 passed**.
- All canonical `src-js/*.js` modules, desktop `js/app.js`, and Android WebView `js/app.js` passed `node --check`.
- Desktop and Android WebView bundles rebuilt successfully.

## Known verification gaps

- `node verify-bridge.cjs` continues to fail one existing static source-layout assertion at `setAgentChromeMode();` (line 157). It is unrelated to the files changed in this phase.
- The full `node --test tests/*.test.js` run reached test 427 before the 240-second command limit and did not produce a complete result. The stale auto-repair interval assertion observed in that run was fixed afterward, but the full suite was not rerun.
- No Android Gradle/Kotlin compilation, APK build, physical-device stream test, or measured latency/memory benchmark was performed.
