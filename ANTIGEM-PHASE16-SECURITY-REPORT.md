# Phase 16 — Security Report

## 1. Device access boundaries respected

- No SELinux bypass was attempted. `pm install`, `install-create/install-write` and stdin reverse mode were tested and failed with real permission/context errors; the failing session was abandoned with `pm install-abandon`.
- No unauthorized input injection was used. `/system/bin/input keyevent` was probed once and correctly rejected with `INJECT_EVENTS`; no further event injection was attempted.
- No system permission was modified and no credential was rotated, deleted or exposed.
- The required port `18764` was probed with `net.Server.listen` (EADDRINUSE) and an HTTP connect. No attempt was made to seize or spoof the existing listener.

## 2. Bridge smoke security evidence (real device, free loopback port)

- Loopback bind confirmed by `--bind 127.0.0.1` and server log `running at http://127.0.0.1:<port>`.
- Framed header `x-ag<12-char-token>_9qx` matched upstream `pkg/security/security.go`.
- Unauthenticated `/api/opencode/status` and `/api/opencode/x/event` → `401`.
- Authenticated requests → `503 disabled`, proving auth passed without pretending a model turn occurred.
- Authenticated `POST /api/shutdown` → `200`; health refused afterward.
- Test token was generated for the smoke only and appears in no deliverable, source or APK.

## 3. Static security invariants preserved

- Upstream HEAD and bridge SHA-256 unchanged; ELF64 AArch64 verified.
- Fresh PTY environment (no inherited `environ` copy); sensitive env names rejected.
- Phase 13 signal endpoint and Phase 14 approval audit unchanged.
- Phase 15 self-test remains debug-only and never changes permission mode; privileged steps are skipped unless mode is `all`.
- CLI routes `/opencode/run`, `/run/read`, `/run/cancel`, `/run/probe` unchanged.
- No new network listener, MCP server, remote fallback, auto-approval or credential path introduced.

## 4. Live app security tests not performed

Permission dialogs/denials, browser/network/Git approvals, live secret logging, SAF document permission handling and no-escalation behavior require ADB/UI access and are **BLOCKED** or **NOT TESTED** in this environment. They are listed in the manual checklist and are not claimed as passed.
