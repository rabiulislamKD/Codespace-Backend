# Phase 20 — Free-Model Diagnostic

## 1. Model availability (real CLI output)

`opencode models` succeeded on the shell-visible official v2 CLI and listed free models including:

- `opencode/hy4-flash-free`
- `opencode/beam-free`
- `opencode/big-pickle`
- `opencode/flint-40b-free`
- `opencode/deepseek-v4.1-flash-free`
- `opencode/nemotron-3.5-lightning-free`
- `cline/dots-3-note-free`
- `cline/openrouter-free`

So model discovery is working and free identifiers are present. **A successful model listing is not proof of inference.**

## 2. Selected configuration (inspected without exposing secrets)

`.config/opencode/opencode.json` top-level model is `fallback/auto`; configured provider IDs are `cline`, `fallback`, `gizmo`. No provider secret values were printed or modified.

## 3. Real inference attempts and actual errors

| Attempt | Command | Observed error | Classification |
| --- | --- | --- | --- |
| 1 | `opencode run "Reply with exactly OK."` | `Error: ConnectionRefused: Unable to connect. Is the computer able to access the url?` | Local background service unavailable / wrong endpoint — **not a provider error** |
| 2 | `opencode service start` | Started loopback service at `http://127.0.0.1:28570` | Service startup OK; password protected |
| 3 | `opencode run --server http://127.0.0.1:28570 "Reply with exactly OK."` | `Error: Server at http://127.0.0.1:28570 requires a password; set OPENCODE_PASSWORD` | **Local service authentication required** — not 401/403/429 from a provider |

No `provider.free-limit`, `FreeUsageLimitError`, HTTP 401/403/429, `retryAfterMs`, network proxy error, or unsupported-model error was observed in these attempts.

## 4. Why this is not a v1 free-model failure

The active CLI is v2; model discovery includes free models. The blocking errors are local service connectivity/authentication in this sandbox, not v1 client incompatibility and not server-side free-tier rejection. No quota reset information was observed because no provider error was received.

## 5. Existing structured error handling

`19-activitybar-composer.js` already classifies provider errors from the OpenCode event envelope, preserves `retryAfterMs`, reports `provider.free-limit`/429/quota errors distinctly, and tells the user when the free allowance is exhausted. No spoofed headers or platform identity are used.

## 6. Honest conclusion

A real successful free-model inference request was **not** achieved here. The root cause in this environment is local OpenCode service authentication, not v1 or provider quota. No credential was guessed, rotated or exposed, and no quota bypass was attempted. The service was left loopback-bound and password-protected; it was not disabled by force.
