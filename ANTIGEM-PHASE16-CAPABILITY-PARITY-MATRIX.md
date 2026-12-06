# Phase 16 — Final Capability Parity Matrix

Baseline: Phase 15 matrix and Phase 16 real-device evidence. Upstream pin `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`; bridge `1729db4a…9014`, ELF64 AArch64.

| Capability | Status | Evidence / limitation |
| --- | --- | --- |
| Pinned bridge binary on ARM64 | **Fully implemented — DEVICE PASS** | ELF64 AArch64, correct SHA-256, real execution on Infinix X6881 |
| Bridge loopback bind / dynamic auth / relay+SSE route auth / graceful shutdown | **Fully implemented — DEVICE PASS (free port)** | `health=200`, `401`, `503`, `shutdown=200`, port released; exact port 18764 **BLOCKED** by inaccessible listener |
| Live OpenCode session, real provider/model, streamed assistant output | **NOT TESTED** | no accessible app UI or provider turn |
| Multi-session OpenCode isolation | **NOT TESTED** | requires live app sessions |
| Live SSE payload, reconnect, duplicate suppression, Stop during turn | **NOT TESTED** | route/auth verified; payload stream not exercised |
| Native PTY creation/input/output/ANSI/resize | **Implemented, DEVICE BLOCKED** | source + Phase 15 self-test exist; UI/input unavailable |
| Signals, cancellation, exit codes, process cleanup | **Implemented, DEVICE BLOCKED** | source/build verified; live process observation unavailable |
| Multiple terminal sessions / background jobs | **Implemented, DEVICE BLOCKED** | self-test design exists; not executable from this sandbox |
| Stale-process reconciliation | **Implemented, DEVICE BLOCKED** | `/proc` match logic audited; real app restart unavailable |
| Permission approval/denial, no escalation | **Implemented, DEVICE BLOCKED** | UI dialogs cannot be driven |
| Secret/env rejection | **Implemented, DEVICE BLOCKED for runtime** | static + self-test step; no live app call |
| SAF workspace file operations / path integrity | **Implemented, DEVICE BLOCKED** | SAF picker UI unavailable |
| App install / launch evidence | **BLOCKED** | SELinux blocks install; `am start` gives no verifiable UI evidence |
| Phase 12 autonomous repair live flow | **VM tested, DEVICE NOT TESTED** | real FS/Git/subprocess suite passes; live approval/model turn unavailable |
| Terminal MCP server / tmux / SSH terminals | **Implemented upstream / Missing in CodeSpace (deliberate)** | no duplicate architecture introduced |
| Unified upstream ToolCall UI / persistent memory / plugins | **Partially implemented or deliberately not applicable** | documented in earlier matrices; no new features added |
| AGY `/api/abort`, `/api/models`, `/api/quotas` | **Mocked upstream** | not treated as real by CodeSpace |
| Bundled Bash runtime | **Implemented but disconnected** | `/system/bin/sh` fallback retained |
| CLI compatibility routes | **Fully implemented (static verified)** | `/opencode/run`, `/run/read`, `/run/cancel`, `/run/probe` unchanged |
| GPL source/notices/pinned commit | **Fully implemented** | Gradle verification and archive generation pass |

No capability is marked PASS on the basis of a mock, static audit alone, or an HTTP 200 without matching device behavior.
