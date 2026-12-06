# Test report — CodeSpace v47.7 AntiGem OpenCode integration

Date: 2026-11-24. Environment: Android/Termux workspace, Gradle 8.9, Go 1.26.5,
Node 24.7.0. Results are factual; anything not executed is marked BLOCKED or
NOT TESTED.

## PASS

| Check | Command / evidence | Result |
| --- | --- | --- |
| Original archive integrity | `sha256sum /sdcard/Download/CodeSpace-v47.7-full-source.zip` | `78de712c53c8aaa61c3fe49080b3ff24a09d7b89245d85971ceb71b99a0631c9` |
| Upstream pin | tarball `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`; tree contains `agy_ide_bridge` | PASS |
| Go module requirement | `agy_ide_bridge/go.mod` declares `go 1.26.5` | PASS |
| Bridge build | `GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -trimpath -ldflags='-s -w'` | ELF64 AArch64 shared object, 14,352,680 bytes |
| Bridge binary checksum | `sha256sum libcodespace_opencode_bridge.so` | `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014` |
| Upstream Go tests | `GOOS=android GOARCH=arm64 go test ./...` with local module proxy | all packages ok, 0 failures |
| WebView bundle | `node build-android-web-bundle.cjs` | 30 modules, 881,065 bytes |
| JS regression suite | `node --test tests/*.test.js` | 295 tests, 295 pass, 0 fail |
| Kotlin/Gradle build | `gradle assembleDebug --no-daemon --offline` | BUILD SUCCESSFUL |
| GPL archive | `gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline` | BUILD SUCCESSFUL |
| Shell script syntax | `bash -n scripts/build-antigem-opencode-android.sh` | PASS |
| Secret scan | grep for `ghp_`/`gpk_`/AWS key patterns in source (excluding binaries) | no matches |
| Loopback/auth static audit | Kotlin asserts `127.0.0.1:18764`, dynamic `x-ag<token>_9qx`, no static header | PASS |
| UI preservation static audit | v47.7 single-composer tests pass; no HTML layout changes | PASS |

## BLOCKED

* Live AI turn: the OpenCode account returned `provider.free-limit`,
  `provider.quota`, HTTP 429 and “Free usage limit reached…subscribe to
  OpenCode Go”. No live model output could be requested, so live transcript,
  tool-result and provider-error handling were not exercised end to end.

## NOT TESTED

* Physical device install/launch and Termux `RUN_COMMAND` permission prompt.
* Real bridge process start, health polling, and first-run binary staging.
* Live SSE stream, heartbeat handling and reconnect after a forced disconnect.
* Live permission dialog → `permission/<id>/reply` round trip.
* Live Stop button → `/session/<id>/interrupt` round trip.
* Multi-session event isolation with two concurrently active chats.
* Provider/model compatibility with paid accounts and multiple providers.
* Restore of an existing OpenCode session across app restart.

## FAIL

None in the executed checks above. Unverified behavior is not claimed as passed.
