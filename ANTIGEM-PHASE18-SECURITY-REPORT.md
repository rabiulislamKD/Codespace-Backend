# Phase 18 — Security Report

- Routing change keeps workspace-owned endpoints on the device adapter when an Android workspace is active; it does not expose them externally or add a listener.
- Dev-tool delegation still requires explicit approval via `approve()` and native `/run` approval. No command runs without approval.
- Commands are derived only from actual `package.json` scripts or a user-supplied command; no remote installer, sudo, curl-pipe-to-sh or arbitrary network command is introduced.
- If no script exists, the tools report “Nothing was executed” instead of fabricating success.
- No credential, key or token is read, logged or rotated. UI, bridge, providers, permissions and CLI routes unchanged.
