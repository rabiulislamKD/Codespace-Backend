# Phase 23 — Filesystem / Environment Report

## 1. Workspace boundary

All file tools use `safeFile()` (`MainActivity.kt:4439-4445`), which canonicalizes paths and requires containment under `localRoot`. SAF workspaces remain file-API only; shell/Node/Python/PTY/package operations are explicitly blocked. The capability registry reports `cwdAccess` and `readWrite` per runtime from real workspace state.

## 2. Cross-runtime visibility

- Node, Python, npm and PyPI all resolve scripts/packages under the same `localRoot`.
- Native PTY and `/run` cwd is the same workspace path.
- OpenCode CLI uses `cd <workspace>` explicitly because the Termux process starts in `TERMUX_HOME`.
- Phase 23 fixed the Node service cwd gate mismatch: it now accepts both `filesDir/workspace` and a configured `workspace_dir`.

## 3. Environment handling

- Native PTY uses a fresh controlled environment with sensitive-name rejection; app environment is never copied.
- `/runtime/capabilities` reports `environment` per runtime so the agent cannot assume incompatible env support.
- Remaining divergence (documented, not changed): `/run`, background tasks, LSP and MCP still use separate env recipes; only PTY strips secret-like keys. Unifying them would be a larger change not justified in this reliability phase.

## 4. Encoding / large files / temp files

Existing implementations already use UTF-8 for PTY decoding and file reads, bounded buffers (1.5 MB Node output, 512 KB inline sources, 200 KB terminal snapshots) and app-private temp directories. No change was made.

Status: source-level **PASS**; live cross-runtime file checks **NOT TESTED** in app.
