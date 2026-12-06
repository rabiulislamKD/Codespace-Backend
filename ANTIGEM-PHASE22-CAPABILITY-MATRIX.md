# Phase 22 — Capability Comparison

Status labels: **PASS** (verified in source/runtime), **FAIL**, **BLOCKED**, **NOT TESTED**, **NOT APPLICABLE**, **PARTIAL**.

| Capability | Existing CodeSpace | AntiGem Linux (~400 MB rootfs) | Integration needed | Status |
| --- | --- | --- | --- | --- |
| Android/Termux shell | `AndroidOpenCodeRuntime` runs official OpenCode via Termux `RUN_COMMAND`; `/system/bin/sh` + native PTY | Same Termux-based userspace, relocated to `ai.antigem` with apt hooks | None — already present | **PASS** |
| Linux userspace | No separate rootfs; Android app UID + Termux paths | Full preconfigured `usr/`+`home/` tree (~400 MB ZIP) | Not needed; duplicate and higher risk | **NOT APPLICABLE** |
| Bash | Bundled runtime class exists but Gradle asset/task absent → fallback `/system/bin/sh`; Termux path available on device | `bash` in `$PREFIX/bin`, shell init written by installer | No change; honest fallback documented | **PARTIAL** |
| Core GNU utilities | Android toybox + Termux coreutils when installed; no full Debian coreutils bundle | Provided by Termux packages in rootfs | No change | **PARTIAL** |
| Python | Chaquopy 3.13 embedded, pure-Python wheel installer | Termux Python via apt | No change | **PASS** |
| Node.js/npm | nodejs-mobile 24.22.1 pinned, npm registry installer with lifecycle scripts disabled | Termux Node/npm via apt | No change | **PASS** |
| Git | JGit-backed `/git/*` routes; git CLI available via Termux on device | Termux git via apt | No change | **PASS** |
| Package manager | npm + PyPI verified installers with approval and path jails | Termux apt/dpkg/pkg with relocation hooks | No change | **PASS** |
| Process management | NativePty, tracked CLI runs, session metadata, stale reconciliation | ProcessBuilder + Termux TerminalSession | No change | **PASS** |
| Filesystem isolation | `safeFile()` canonical workspace jail, SAF rejection for PTY/run | App-private files tree; extraction path containment gaps | Do not adopt weaker extraction model | **PASS** |
| OpenCode compatibility | Official v2 CLI via Termux, native auth, real free-model inference proven in Phase 21 | Same official CLI run through relocated Termux | Must not change working path | **PASS** |
| Integrity of downloaded runtime | Gradle SHA-256 pin for bridge, pinned Node/xterm assets | Rootfs has only shallow structural check, no hash/signature | Do not adopt | **FAIL (upstream)** |
| License notices for runtime | GPL notices and pinned source archive | Rootfs license manifest absent | Do not redistribute | **BLOCKED (upstream)** |

Conclusion: all capabilities CodeSpace needs are already implemented through Termux/Android-native adapters. The AntiGem rootfs would duplicate them while introducing unverified integrity, weaker extraction containment and unclear license obligations.
