# AntiGem OpenCode bridge integration — v47.7 status

## What was integrated

The real pinned AntiGem Go bridge (`Santoshkurmi/antigem` commit
`3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`) was built for Android ARM64,
packaged inside the APK, and wired into CodeSpace's existing OpenCode chat path
through a Kotlin supervisor/client. The bridge owns one `opencode serve`
process and is bound only to `127.0.0.1:18764`.

The v47.7 single Send/Stop composer button, all existing CLI routes, session
storage, workspace/SAF mirroring, provider/model handling, permission dialog,
quota/error handling and Free/Paid rules were preserved. No new UI controls,
voice features, remote fallback, fake responses or invented APIs were added.

## Stage 1 note

`CodeSpace-v47.7-AntiGem-OpenCode-Stage1.zip` and the named Stage 1 files were
not present in accessible storage. They were reconstructed into a fresh working
copy from the verified original archive
(`CodeSpace-v47.7-full-source.zip`, SHA-256
`78de712c53c8aaa61c3fe49080b3ff24a09d7b89245d85971ceb71b99a0631c9`), using
the pinned upstream source as the contract. The original archive was not
modified.

## Verification summary

| Area | Status |
| --- | --- |
| Original archive checksum | PASS |
| Upstream pinned source provenance | PASS |
| Go 1.26.5 ARM64 bridge build | PASS |
| Upstream Go test suite (`GOOS=android`) | PASS |
| Kotlin/Gradle debug build | PASS |
| WebView JS tests | PASS (295/295) |
| GPL corresponding-source archive | PASS |
| Loopback bind + dynamic auth header | PASS (static audit) |
| Single-composer UI preservation | PASS |
| Physical device end-to-end | NOT TESTED |
| Live bridge start / Termux permission | NOT TESTED |
| Live SSE transcript / tools / permissions / stop | NOT TESTED |
| Live AI turn | BLOCKED (OpenCode free quota exhausted, HTTP 429) |

See `TEST-REPORT-ANTIGEM-OPENCODE.md` and `KNOWN-ISSUES-ANTIGEM-OPENCODE.md`.
