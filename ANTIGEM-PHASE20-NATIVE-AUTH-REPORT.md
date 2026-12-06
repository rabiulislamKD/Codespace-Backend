# Phase 20 — Native Authentication Report

## 1. Real CLI evidence

- `opencode --version` → `opencode vv2.0.32-android-termux.1`.
- `opencode auth list` → one entry: provider `ClinePass`, source `environment` (`CLINE_API_KEY` name only; value not printed or stored by CodeSpace).
- `opencode models` succeeded and listed native/free models.
- The app-launched binary at `termux:/data/data/com.termux/files/usr/bin/opencode` cannot be executed from this sandbox; its version (`v2.3.0`) comes from earlier user diagnostics.

## 2. CodeSpace behavior after repair

- If no external API key is saved, CodeSpace no longer generates or injects `OPENCODE_CONFIG`; the official CLI uses its own config directory and native auth.
- Native auth presence is detected via `opencode auth list` and mapped to `native-session` / `native-session-and-external-key` states.
- Saved external provider keys still create an `OPENCODE_CONFIG` and remain available for providers that require them.
- `authenticated` no longer means "saved key exists"; it means native session OR external key is present, with an explicit note that neither proves a successful model request.

## 3. Security

- No auth token/API key value is read from `opencode auth list` output; only the source token is retained.
- Native auth files are not copied, modified or deleted.
- No credential rotation occurred.
- If native login is absent and no external key is configured, status reports `not-configured`; the user must use the official `opencode auth login` flow.

## 4. Not verified

A successful native-auth inference request was not completed here because the local OpenCode service requires `OPENCODE_PASSWORD` and no real provider request was sent. No quota state is claimed.
