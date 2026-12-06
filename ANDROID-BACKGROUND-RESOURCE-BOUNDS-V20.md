# CodeSpace v20 — Android background resource bounds

## Changes

- `AndroidLanguageServerHost`: replaced the unbounded cached reader pool with an 8-thread bounded `ThreadPoolExecutor`. This matches the maximum of four active language-server sessions, each with separate stdout/protocol and stderr readers. Rejected submissions remove the partially registered session, terminate its process, and return a clear retryable error.
- `UWBMessageHandler`: capped long-lived SAF directory watchers at four and replaced the unbounded fixed-pool work queue with a bounded queue. Watcher capacity errors are returned through the normal JSON-RPC error path. Shutdown still stops and clears watchers and interrupts the executor.
- `UWBWebSocketServer`: bounded shared request execution to four workers and 64 queued requests. When overloaded, the WebSocket connection receives a retryable bridge-busy response instead of retaining unlimited request closures and payloads.
- Added `verify-android-background-resource-bounds.cjs` with static regression checks for these limits and cleanup paths.

## Verification

- Background resource bounds: 8/8
- Browser bridge verifier: 89/89
- Browser bridge queue regression tests: 2/2
- Android LSP host: 25/25
- Android LSP client lifecycle: 18/18
- Android advanced LSP: 11/11
- Android local services: 26/26
- Android agent bridge: 18/18
- Android terminal: 19/19
- Android runtimes: 22/22
- Android SAF execution: 23/23
- Android Node runtime: 50/50
- Desktop browser bundle rebuilt successfully.
- Android browser bundle rebuilt successfully (32 modules).

## Not verified

No Android Gradle wrapper or system Gradle executable is available in this environment, so Kotlin compilation, APK packaging, and physical-device lifecycle/stress testing were not run. The checks above are source-level verifiers and JavaScript tests, not runtime benchmarks.
