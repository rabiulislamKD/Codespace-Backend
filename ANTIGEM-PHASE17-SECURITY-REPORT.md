# Phase 17 — Security Report

- No credential, API key, token or provider secret was read, rotated, deleted or exposed.
- The OpenCode auth change reads only the **count** of saved key identifiers already available to `status()`; it never logs or returns key values. The new `authenticationNote` explicitly states that the boolean is not live provider validation.
- No new approval bypass: `install_tool` remains in the gated `codebase` group with its existing approval workflow; no tool was force-enabled.
- The AGENT_NOTE change points the model to actual tools (`run_command`) rather than nonexistent ones; no privileged capability was added.
- No network listener, remote fallback, permission-mode change, UI control, voice feature or bridge change was introduced.
- Upstream pin and bridge SHA-256 remain unchanged; GPL archive includes the modified sources and reports.
