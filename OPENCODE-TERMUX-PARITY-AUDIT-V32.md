# OpenCode ↔ Termux parity audit — CodeSpace v32

## Termux baseline supplied by the user

The user confirmed that these two models work in Termux:

- `opencode/hy4-flash-free`
- `opencode/big-pickle`

The supplied Termux output reported:

- OpenCode CLI: `v2.3.2`
- Executable: `/data/data/com.termux/files/usr/bin/opencode`
- `opencode auth list`: `No authenticated integrations`
- Home: `/data/data/com.termux/files/home`
- Data: `/data/data/com.termux/files/home/.local/share/opencode`
- Cache: `/data/data/com.termux/files/home/.cache/opencode`
- Config: `/data/data/com.termux/files/home/.config/opencode`
- State: `/data/data/com.termux/files/home/.local/state/opencode`
- Temporary data: `/data/data/com.termux/files/usr/tmp/opencode`
- Binary cache: `/data/data/com.termux/files/home/.cache/opencode/bin`
- Logs: `/data/data/com.termux/files/home/.local/share/opencode/log`
- Repositories: `/data/data/com.termux/files/home/.local/share/opencode/repos`
- The supplied environment filter printed no `OPENCODE_*`, `OPENAI_*`, `ANTHROPIC_*`, or `GOOGLE_*` variable names.

## Deep comparison

| Area | Termux baseline | CodeSpace v31 / earlier | CodeSpace v32 |
|---|---|---|---|
| Executable | `/data/data/com.termux/files/usr/bin/opencode` | Same path was configured, but a bundled runtime probe could claim availability even though the chat launcher still used Termux | Probe and launcher now both select the Termux CLI path; no false bundled-runtime success |
| Shell | Termux login environment | Commands used Termux `bash -lc` | Same `bash -lc` startup and explicit Termux Bash path; parity probe verifies the resolved executable from that login shell |
| Home / prefix | `/data/data/com.termux/files/home` and `/data/data/com.termux/files/usr` | RUN_COMMAND started in Termux home | Same home remains the command working directory; parity report now checks live `$HOME` and `$PREFIX` too |
| OpenCode paths | Default paths under Termux home and Termux prefix | Native paths used unless a CodeSpace external-key config was injected | Same; runtime status now executes `opencode debug paths` and compares the actual returned paths against the supplied baseline |
| Environment | No matching provider/OpenCode environment variable names were shown | Login shell inherited Termux environment; chat could add `OPENCODE_CONFIG` only when CodeSpace had saved provider keys | No synthetic provider environment variables; runtime report records only matching variable names, never values; an empty `grep` result is treated as normal; it separately reports whether CodeSpace injects a config for chat |
| Native auth | `auth list` reported no integrations | Native auth status was read without exposing secret values | Same; empty auth output is not miscounted as an authenticated integration, and it is not used to block a free-model request |
| Server mode | Normal Termux OpenCode uses the shared per-user server by default | Chat forced `--standalone`; model discovery could use a private server fallback | Chat and model discovery now use the normal shared-server mode; no private-server fallback remains |
| Model discovery | `opencode models` | Discovery could inject an empty config and had a private-server fallback | Runs the normal `opencode models` command; preserves native config when no non-empty CodeSpace keys exist |
| New session | OpenCode generates its own `ses_*` ID | CodeSpace fabricated a `ses_*` ID and passed it as `--session` | New chat omits `--session`; the ID emitted by OpenCode JSONL becomes the canonical session ID |
| Polling/cancellation | Not applicable to the interactive Termux shell | One ID served as both OpenCode session and CodeSpace process key | A separate `run_*` handle is used for `/read`, `/probe`, and `/cancel`; actual `ses_*` remains for chat continuation |
| Selected model | Exact provider/model ID | Selected ID was passed to `--model` | Exact ID remains passed to `--model`; both user-confirmed IDs are accepted |
| Free label | Big Pickle and Hy4 Flash Free are free in the current Console catalogue | Suffix-only classification incorrectly labelled Big Pickle paid | Big Pickle is handled as an explicit no-suffix free model; Hy4 continues to match `-free` |
| Working directory | Termux starts in the directory from which the user launches it | CodeSpace changes directory to the selected Android project | Intentional difference: the CLI works on the CodeSpace-selected workspace, using a SAF mirror if required |
| Interaction mode | User may be using the full-screen TUI | CodeSpace used non-interactive `opencode run --format json` | Still non-interactive `run` mode; it now uses the shared server, but is not a TUI clone |

## Defects corrected in v32

1. **Private-server mismatch removed.** CodeSpace had been forcing `--standalone` for chat. v32 launches `opencode run --format json` without that flag, allowing the default shared per-user server to manage configuration, integrations and sessions.
2. **Private model-discovery fallback removed.** Discovery no longer switches to `--standalone` when the shared command fails. A discovery failure is shown as an error instead of presenting a potentially different private-server model list.
3. **False runtime selection removed.** The runtime probe previously preferred a bundled executable even though the execution lifecycle dispatched through Termux. v32 probes the Termux executable actually used by chat.
4. **Fake session IDs removed.** New sessions no longer pass a fabricated `ses_*` value to `--session`; OpenCode creates and reports the real one.
5. **Run/session identifier collision removed.** The frontend retains a separate process `run_*` handle for all lifecycle calls after it learns the real OpenCode session ID.
6. **Empty generated config avoided.** Model discovery and chat only inject CodeSpace's generated `OPENCODE_CONFIG` when non-empty external provider keys are actually saved. Blank key entries no longer count as configured keys.
7. **Free-model label corrected.** The UI recognises both `opencode/big-pickle` and model IDs ending in `-free`.
8. **Runtime parity report added.** `codespace_runtime_check` now includes the actual `opencode debug paths` output, compares it with the expected Termux paths and live `$HOME`/`$PREFIX`, and prints only selected environment-variable names—not values. No matching environment variables is treated as a valid clean result.

## What still differs / what is not yet proven

- CodeSpace uses the documented non-interactive `opencode run --format json` command; Termux TUI interaction is not identical. OpenCode documents `run` as the non-interactive command and `--session` as a continuation flag.
- The user has not yet specified whether the successful Termux test used the full-screen `opencode` TUI or `opencode run`. A direct test of the same non-interactive command in Termux would isolate that remaining difference.
- The new path/environment parity report must be run on the Android device to validate the actual live RUN_COMMAND environment. This build environment cannot access that device. The report also compares the live CLI version against your supplied `v2.3.2` baseline.
- No live model request or Android APK build was run here. Therefore the HTTP 429 is not claimed to be fixed. The source now removes the verified server-mode, model-discovery and session-routing mismatches, but only a device request can confirm the remaining provider response.

## Official references

- OpenCode CLI documentation: normal CLI clients use the shared per-user background server by default; `--standalone` selects a private server.
- OpenCode CLI commands documentation: `opencode run` is non-interactive, `--format json` emits JSONL, and `--session` continues an existing session.
- OpenCode Console model catalogue: Big Pickle and Hy4 flash Free are currently listed as free. Free offers are temporary and provider quotas can still apply.
