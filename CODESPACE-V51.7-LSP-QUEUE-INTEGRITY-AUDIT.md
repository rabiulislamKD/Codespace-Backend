# CodeSpace v51.7 — LSP Protocol Queue Integrity

**Release:** `3.19.1-android-v51.7` · versionCode `31877`  
**Base:** uploaded `CodeSpace-Android-LSP-Resource-Operations-v51.6.zip`  
**Scope:** bounded LSP inbound-message queue and JSON-RPC response buffering

## Problem found

The v51.6 host silently removed the oldest queued protocol messages when either the message-count or byte limit was reached. It also cleared the entire JSON-RPC response map at 100 entries. Those behaviors could discard ordered notifications or responses that callers were waiting for, while leaving the language-server session apparently usable.

## Change

- Replaced queue eviction with fail-closed overflow handling. If a message cannot fit within the existing 200-message / 1,000,000-byte limits, the host records a bounded protocol diagnostic, marks the session stopped, destroys the child process, and wakes blocked queue readers.
- Removed response-map clearing. If a new response would exceed the existing 100-response bound, the session is stopped with a diagnostic instead of silently losing older responses.
- Preserved already-queued messages and any response already recorded when overflow is detected.
- Kept the existing queue limits, session limits, process supervision, JSON-RPC framing, response lookup API, and reader pool. No second queue or process manager was introduced.
- Advanced Android version metadata to `3.19.1-android-v51.7` / versionCode `31877`.

## Independent second review

A separate review enumerated every mutation site for `inbound` and `responses`. The only remaining `inbound.removeFirst()` is the normal consumer read path, where byte accounting is decremented. No queue eviction or response-map clear remains. The overflow handler uses the existing reentrant queue monitor, wakes waiters, bounds diagnostic text, and terminates only the affected session. Existing queued messages are not discarded by the overflow branch.

The first regression run caught stale v51.6 version assertions in the existing integration test. Those assertions were updated to v51.7, then the focused suite passed. This was a real integration issue caught and corrected during the second review.

## Verification

- Focused LSP workspace-edit engine and integration tests: **32/32 passed**.
- New LSP queue-safety source verifier: **5/5 passed**.
- Root repository verifiers: **43/44 passed**. The one unavailable verifier, `verify-android-workspace-search-behavior.cjs`, could not run because its Kotlin compiler invocation failed with `spawnSync kotlinc EACCES`; this is an environment/tool-permission limitation, not a passing test.
- The 43 successful root verifiers include the updated LSP, Local API, SAF, and Termux native PTY version checks.
- Static second-review checks confirm queue reads retain correct byte accounting and no overflow path evicts queued messages or clears pending responses.

## Not verified

No Kotlin/Gradle compilation, APK build, Android device test, live language-server stress test, or SAF/device test was possible here. The new queue behavior is source-reviewed and statically verified, but it is not runtime- or device-certified. Under sustained overload, the affected language server now stops rather than continuing with a potentially corrupted protocol stream; the user may need to restart that server.
