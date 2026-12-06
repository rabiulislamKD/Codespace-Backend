# Phase 20 — Implementation Report

## 1. Starting point

Phase 20 source is the Phase 19 full source. Upstream pin `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed` and bridge SHA-256 `1729db4a…9014` were verified unchanged before any work.

## 2. Audit result

- The active OpenCode CLI in this environment is v2 (`2.0.32-android-termux.1` shell-visible; app diagnostics previously reported v2.3.0). No `opencode-ai@1.19.5` v1 executable is active.
- CodeSpace launches the official Termux path `/data/data/com.termux/files/usr/bin/opencode` through a Termux login shell (`AndroidOpenCodeRuntime.kt:47, probeTermux()`). No third-party/forked path is used.
- `opencode models` succeeds and lists free models; selected model is `fallback/auto` with providers `cline`, `fallback`, `gizmo`. No config or credential was changed.
- Real inference attempts failed before reaching a provider: first local service connection refused, then explicit service connection required `OPENCODE_PASSWORD`. This is local service auth, not v1 incompatibility or provider quota.

## 3. Changes made

No CLI upgrade or credential change was required. A v1→v2 upgrade would have replaced a working official v2 installation unnecessarily and was therefore not performed.

The genuine auth defect was repaired in existing code:

- `MainActivity.localOpenCodeRun()` no longer generates/injects `OPENCODE_CONFIG` when no external provider key is saved, so the official CLI keeps its native config/auth. `--model` still preserves the user's selection.
- `AndroidOpenCodeRuntime.status()` now detects native OpenCode auth via read-only `opencode auth list` (source tokens only), reports `authenticated` from native session OR saved key, and distinguishes four authentication states.
- `19-activitybar-composer.js` auth-error guidance now mentions official native login as well as API keys; paid-provider key support is unchanged.

Phase 20 deliverables add audit/diagnostic/auth/test/security/remaining-issue reports, a version/error-classification regression suite, and Phase 20 release metadata. Version identity is unchanged.

## 4. Preserved behavior

UI, bridge, CLI routes, providers, credentials, local execution, permissions, GPL notices and pinned upstream source unchanged. No auto-approval, spoofed platform header, quota bypass or remote fallback introduced.
