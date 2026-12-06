# Phase 20 — Remaining Issues

## 1. Unresolved for this phase

- A real successful free-model inference request was not completed. The local OpenCode CLI service requires `OPENCODE_PASSWORD`, which is not available in this sandbox; no provider request was sent.
- Provider quota state is unknown because no provider error was received. No `provider.free-limit`, `retryAfterMs`, 401, 403 or 429 was observed here.
- The app-launched Termux binary (`/data/data/com.termux/files/usr/bin/opencode`) cannot be executed or inspected from this sandbox; version evidence for it comes from user diagnostics (`v2.3.0`).

## 2. Not defects

- v1 is not active; no upgrade was required.
- Model listing works and free models are present.
- Local service password protection is expected security behavior, not a bug.
- Saved-key-based `authenticated:true` remains explicitly not live provider validation.

## 3. Defects fixed

- CodeSpace no longer injects a generated `OPENCODE_CONFIG` when no external provider key is saved, preserving the official CLI's native config/auth.
- Auth status now distinguishes native session, external key, both, and not configured; it no longer treats missing external keys as missing authentication.
- Auth-error guidance mentions official native login as well as API keys.

Version identity, CLI, providers, credentials and UI unchanged.

## 4. Required next action

On a device/session with the legitimate local service password and the user's existing credentials, run a minimal real model request through the app's official v2 CLI. Capture the structured provider result/error. If `provider.free-limit`/429 with `retryAfterMs` appears, report genuine quota exhaustion and reset time; do not bypass it.
