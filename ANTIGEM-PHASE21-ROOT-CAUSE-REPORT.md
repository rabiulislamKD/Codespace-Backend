# Phase 21 — OPENCODE_PASSWORD Root-Cause Report

## 1. Complete launcher trace

`MainActivity.localOpenCodeRun()` builds:

```
[env OPENCODE_CONFIG=<staged config> if saved external keys exist] '/data/data/com.termux/files/usr/bin/opencode' run --standalone --format json --model <model> -- <prompt>
```

`AndroidOpenCodeRuntime.startRun()` wraps that command in a Termux `RUN_COMMAND` invocation:

```
/system/bin/bash -lc '( cd <workspace> || exit 78; exec <command> ) > out 2> err & cli=$!; … wait "$cli"'
```

So CodeSpace uses Termux `RUN_COMMAND` only to launch a **CLI subprocess**, not to connect to the managed OpenCode service.

## 2. Where OPENCODE_PASSWORD comes from

`.config/opencode/service-android-termux.json` contains a `password` key (value never printed). It belongs to the **managed background service** started by `opencode service start`, which is what Phase 20 accidentally used during manual testing.

Phase 20 attempted:

```
opencode run --server http://127.0.0.1:28570 "…"
```

That path correctly demanded `OPENCODE_PASSWORD`; it is **not** the path CodeSpace uses.

## 3. Why the earlier diagnosis was incomplete

- We passed `--standalone` before the subcommand (`opencode --standalone run …`), which the CLI rejected.
- The correct syntax is `opencode run --standalone …`.
- With `run --standalone`, the CLI starts a private server for that invocation and does not require the managed service password.

## 4. Resolution

No code change is needed for password propagation. Passing the managed-service password into the CLI subprocess would be unnecessary and would weaken isolation.

Real proof: the exact CodeSpace-style command was executed on this ARM64 device with native auth and no external API key; it returned exit 0 and a real model response (see `ANTIGEM-PHASE21-REAL-INFERENCE-REPORT.md`).

## 5. Classification

| Check | Status |
| --- | --- |
| Password source identified (managed service config, secure) | **PASS** |
| CodeSpace path uses `--standalone` CLI subprocess | **PASS (source audit)** |
| Managed service password required by CodeSpace path | **NO** |
| Password propagated to CLI | **NOT NEEDED** |
| In-app live chat-path confirmation | **BLOCKED** (no UI automation) |
