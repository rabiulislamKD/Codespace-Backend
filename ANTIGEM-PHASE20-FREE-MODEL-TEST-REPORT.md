# Phase 20 — Free-Model Test Report

## 1. Checks performed

| Check | Result | Evidence |
| --- | --- | --- |
| Actual executable and version | PASS | official v2 CLI, `vv2.0.32-android-termux.1` |
| Native login status | PASS (detection) | `opencode auth list` → `ClinePass … environment`; no secret value read |
| Free model availability | PASS | `opencode models` lists `opencode/hy4-flash-free`, `opencode/beam-free`, `cline/openrouter-free`, etc. |
| Selected model preserved | PASS (config inspection) | `.config/opencode/opencode.json` model `fallback/auto`; `--model` still passed by CodeSpace |
| Real inference without external key | **BLOCKED** | local service requires `OPENCODE_PASSWORD`; no provider request was sent |
| Silent fallback to paid model | PASS (source audit) | no auto model fallback added; selected model kept; quota errors do not switch models |
| Quota exhaustion observed | NO | no `provider.free-limit`, 429 or `retryAfterMs` received in this environment |

## 2. Error evidence (credential-safe)

- `opencode run` → `ConnectionRefused` before provider contact.
- `opencode run --server http://127.0.0.1:28570` → `Server requires a password; set OPENCODE_PASSWORD`.
- No provider error payload was captured, so no provider status can be claimed.

## 3. Honest conclusion

Free-model availability and native-auth detection are verified. A **real successful free-model inference request without an external API key was not achieved** in this sandbox, so the completion criterion is not met here. The blocker is local service authentication, not v1 incompatibility or proven quota exhaustion.
