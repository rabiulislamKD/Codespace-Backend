# Phase 19 — Port 18764 Diagnostic

## 1. Earlier observation (Phase 16/18)

- `net.Server.listen(18764,'127.0.0.1')` returned `EADDRINUSE`.
- A TCP connect to `127.0.0.1:18764` succeeded but no HTTP bytes were returned within 3–4 s.
- `/proc/net/tcp` and `fuser` could not identify the owning process from this app UID (`Permission denied`).
- No UI input, adb or package-install capability exists in this sandbox, so the listener could not be stopped or attributed to a PID from here.
- Conclusion at that time: listener held by a process in another UID/process not inspectable from this sandbox. It was classified **BLOCKED**, not a product defect.

## 2. Phase 19 re-test

Device checks:

- `getprop ro.product.cpu.abi` → `arm64-v8a`
- `getprop ro.build.version.release` → `14`
- `pm path com.codespace.android` → installed APK path
- `net.Server.listen(18764,'127.0.0.1')` → **BIND FREE**

The previously observed listener is gone. No settings, permissions, bridge source or system controls were changed to release it. The blocker was transient/environmental.

Launching `am start -n com.codespace.android/.MainActivity` did **not** occupy port 18764; the app does not auto-start the bridge on launch, which matches the design (bridge starts on demand from the UI).

## 3. Real bridge acceptance on the required port

The pinned bridge binary was copied to an app-private folder, made executable, and started with:

```
--no-hub --no-claude --no-codex --no-opencode -t <12-char-test-token> -p 18764 --bind 127.0.0.1
```

Observed evidence (`p19_bridge_18764_out.txt`):

```text
health=200
status_unauth=401
status_auth=503
sse_unauth=401
sse_auth=503
shutdown=200
health_after=0
loopback_log=true
stopped_log=true
```

- Health OK on loopback `18764`.
- Relay and SSE endpoints reject requests without the dynamic framed header (`x-ag<token>_9qx`).
- Authenticated requests reach the real OpenCode handler and honestly report `503 disabled` because OpenCode was intentionally disabled for this isolated smoke.
- Authenticated graceful shutdown returned `200`; subsequent health connection was refused and the process log confirmed shutdown.

## 4. Classification

| Check | Status |
| --- | --- |
| Port 18764 bind availability | **PASS** (free on re-test) |
| Bridge loopback bind on 18764 | **PASS** |
| Dynamic auth on relay/SSE | **PASS** |
| Health endpoint | **PASS** |
| Graceful shutdown + port release | **PASS** |
| Listener ownership during the earlier EADDRINUSE window | **BLOCKED** (another UID/process; not inspectable from this sandbox) |
| Bridge start through the actual CodeSpace UI on 18764 | **BLOCKED** (no UI automation) |

No product defect was found. No code change was made for this diagnostic.
