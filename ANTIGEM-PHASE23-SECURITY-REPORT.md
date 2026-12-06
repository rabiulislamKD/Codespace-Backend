# Phase 23 — Security Report

- New capability/process endpoints are read-only and return no credentials, tokens or environment values. `runtime_capabilities` reports source tokens only where a real auth probe exists; it never returns key values.
- New agent tools reuse existing approval flows. `node_exec`/`python_exec` call existing native routes that already require `requestLocalApproval`; no auto-approval was added.
- PTY detection uses an invalid fd probe (`resize(-1,...)`) and cannot alter state.
- Node cwd validation was broadened only to the explicitly configured workspace directory, preserving canonical containment; SAF remains blocked.
- Workspace jail, bridge loopback auth, dynamic token, credential redaction, permission modes, UI, providers and pinned upstream/bridge are unchanged.
- No remote fallback, root access, credential rotation or permission bypass was introduced.
