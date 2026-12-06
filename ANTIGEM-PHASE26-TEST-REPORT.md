# AntiGem Phase 26 — Test Report (actual results)

Environment: Linux x86_64 sandbox, Node v22.23.5, OpenJDK 21 (compiler via `jdk.compiler` module). **No Android SDK, Gradle, Kotlin compiler, emulator or device.**

## Build status
- Android/Gradle build: **NOT RUN** (unavailable). Updated APK: **not produced**.
- `WorkspaceTransaction.java` and `WorkspaceRenamePlanner.java`: compiled with `javac -Xlint:all`, 0 warnings, 0 errors.
- `MainActivity.kt`: **not compiled**. Hand-reviewed; bracket balance matches the original; Java/Kotlin interop is by standard SAM/field access but unproven.
- Device test: **NOT RUN**.

## 1. Executed tests — real Java engine (`tests/java/WorkspaceTransactionHarness.java`): 27 passed, 0 failed
Requirement → test: 1 approved T01; 2 denied T02; 3 timeout T03 (latch model; the Kotlin latch itself is not executed); 4 invalid path T04a; 5 duplicates T05; 6 partial failure & rollback T06a–e, reverse order, half-written file, silent corruption, explicit rollback-failure report, restore verification; changed/deleted during approval T06f–g; unsafe read (binary/NUL/non-UTF-8/oversize/surrogates) T06h; limits T06i; no-op T06j; 7 rename approved T07 (incl. `$` names, literal `$1` replacement, boundary cases); 8 denied T08; 9 timeout T09; 10 partial failure/rollback T10; 11 incomplete scan T11a–e (truncated, oversize, unreadable, non-UTF-8, 32 MB budget, 200-file cap, traversal, invalid names); 12 bypass T12/T12b (null, denying and throwing approvers; bounded dialog summary); 14 real-disk round trip T14a (CRLF, BOM, Unicode byte-exact; on-disk rollback).
One test initially failed because **my expected count was wrong** (5 correct replacements, not 6); the expectation was fixed after manual verification, not the code.

## 2. Static contract tests over `MainActivity.kt` (not execution): 66 passed (50 route-matrix + 16 other)
Routes → only guarded write path; approval/validation ordering; truncation flag; path validation; permission modes and 30 s timeout rule present in `requestLocalApproval`; routine set unchanged; 50-route permission matrix; SAF ops; browser gates; accepted-risk routes documented; no secrets in logs/audit; response shapes; UI byte-identical (93 files); no new dependencies. File total: 67 tests in `antigem-phase26-native-permission.test.js` (1 executes the Java harness + 66 static), 67 passed, 0 skipped.

## 3. Regression
| Suite | Phase 25 baseline | Phase 26 |
|---|---|---|
| `node --test tests/*.test.js` | 444 tests, 407 pass, 37 fail | 511 tests, 473 pass, 38 fail |
| Root `verify-android-*.cjs` (27 scripts) | 14 exit 0 / 13 exit 1 | identical exit codes per script |

The 37 baseline failures are environmental/pre-existing (GPL archive identity, ARM64-device smoke, pinned upstream binary, child-process chains, termux). The one extra failure, `v47 [8b] a live child tree can be signalled…`, is **flaky on the untouched Phase 25 source** (failed 2 of 3 isolated runs there, passed once) and is unrelated to these changes. Existing "regression tests for file and terminal operations" are those suites; no terminal/file Kotlin code paths other than the two routes were altered, but they could not be executed on Android.

## Not run / not proven
Android compile, Gradle unit tests, instrumented/device tests, real dialog and SAF behavior, smart/auto/ask/all behavior at runtime, the Kotlin 30 s latch under a real UI.
