# Phase 22 — Architecture Decision

## Decision: **Option A — reuse the existing Termux environment; do not integrate the AntiGem rootfs**

### Evidence supporting A

1. AntiGem's ~400 MB artifact is a preconfigured Termux `usr/`+`home/` tree, not a distinct Linux distribution. CodeSpace already executes official OpenCode v2 through Termux `RUN_COMMAND` (`AndroidOpenCodeRuntime.kt:47, probeTermux/startRun`).
2. CodeSpace already has pinned Node.js Mobile 24.22.1, Chaquopy Python 3.13, JGit, npm/PyPI installers with approval, and native PTY/process tracking. Adding the rootfs would create two copies of the same tools.
3. The rootfs download has **no checksum or signature**; `validateArchiveIntegrity()` only checks size and archive magic (`LocalEnvironmentManager.kt:1562-1591`). Adopting it would weaken CodeSpace's verification posture.
4. Extraction uses symlink targets verbatim and lacks `..`/canonical containment checks (`rootfsTarget()` `:1647-1659`). CodeSpace's `safeFile()` jail is stronger.
5. No rootfs-specific license manifest or user acceptance was found; redistribution obligations are unclear.
6. Phase 21 proved native-auth free-model inference works through the current launcher (`opencode run --standalone`). Changing the runtime would risk regressing that validated path.

### Options rejected

- **B. Integrate full Linux userspace as optional secondary runtime:** rejected because it duplicates capabilities, adds ~400 MB verified only structurally, introduces weaker extraction and licensing ambiguity, and requires a new runtime adapter.
- **C. Reuse existing compatible rootfs/package cache without duplicates:** no compatible cache is present in this project; AntiGem's rootfs is app-private to another package and cannot be reused safely or legally from here.

### Preserved architecture

- Primary runtime remains Android/Termux.
- Runtime selection stays existing; no automatic remote fallback.
- No new UI, no new engine, no change to OpenCode launcher, providers, credentials or permissions.
- GPL notices and pinned upstream source remain unchanged.

### Source changes

Only release metadata (GPL archive name/report inclusion) and Phase 22 tests/reports are added. No runtime code change is justified, so no replacement APK is published for Phase 22.
