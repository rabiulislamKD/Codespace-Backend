# Phase 21 — Security Report

- `OPENCODE_PASSWORD` exists only in the managed service config (`service-android-termux.json`). Its value was never printed, rotated or copied. No attempt was made to bypass it.
- CodeSpace's `--standalone` path does not use that managed service, so no password propagation is needed. No security control was weakened.
- Native OpenCode auth was used as-is. `opencode auth list` was parsed only for non-secret source tokens; no credential value entered CodeSpace logs, reports or archives.
- No external provider API key was supplied for the free-model test. External provider key support remains intact (static regression verified).
- No UI, provider, credential, bridge, loopback, permission or approval change was made. No remote fallback, auto-approval, spoofed identity or simulated inference was introduced.
- Upstream pin and pinned bridge SHA-256 unchanged; GPL source obligations preserved.
