# OpenCode ↔ CodeSpace Agent MCP Integration (v35)

## Goal

Keep the proven Android Termux `opencode run --format json` execution path, while allowing the OpenCode agent to invoke the same CodeSpace Agent tools instead of having a separate, reduced tool set.

## Architecture

1. `MainActivity.openCodeRun()` starts `AndroidOpenCodeMcpGateway` before launching the CLI.
2. The gateway binds only to `127.0.0.1` on an ephemeral port and creates a 256-bit random bearer token.
3. CodeSpace writes a small OpenCode custom-config overlay containing a remote MCP entry named `codespace`.
4. The bearer token is supplied only as `CODESPACE_MCP_TOKEN` in the Termux child-process environment. The config contains `{env:CODESPACE_MCP_TOKEN}`, not the token value.
5. OpenCode discovers the tool catalogue through MCP `tools/list`.
6. The catalogue is generated dynamically from CodeSpace's existing `toolDefs()` registry. All currently available groups are made visible for this dispatch; internal chat-only controls (`update_plan`, `enable_tools`, and `delegate_subtask`) are excluded.
7. MCP `tools/call` is forwarded into the existing `execTool()` implementation. This preserves CodeSpace workspace routing, permission prompts, checkpoints, and tool-specific behavior rather than duplicating those handlers.
8. Calls are serialized in the WebView bridge so permission dialogs and mutable Agent state are not raced by parallel MCP requests.
9. The gateway is stopped when the Android Activity is destroyed.

## Security boundaries

- The MCP listener is loopback-only; it is not exposed on Wi-Fi or the public internet.
- Requests require a random bearer token checked with constant-time comparison.
- HTTP headers and request bodies are bounded.
- The token is not written into the generated OpenCode config, diagnostic logs, or MCP tool descriptions.
- Tool calls execute through CodeSpace `execTool()`, retaining existing user approval flows. This is not a bypass for CodeSpace permissions.
- OpenCode receives only tools currently advertised by CodeSpace's Agent registry and current runtime capabilities. It does not receive Firebase credentials, raw provider API keys, or private app settings as tools.

## Configuration compatibility

The generated `OPENCODE_CONFIG` file is a non-secret merge overlay containing the CodeSpace MCP endpoint (and provider keys only when the user explicitly saved external provider keys). OpenCode's configuration documentation describes the custom config path as a merge layer between global and project configuration. Native Termux auth/config is therefore retained when no external keys are saved.

## Scope and limitations

This exposes the CodeSpace Agent's registered tools to OpenCode. It does not turn every visual UI control or account-management screen into an AI tool. Tool availability remains conditional on CodeSpace's current workspace, connected bridge, installed runtimes, enabled integrations, and device capabilities. External MCP tools are available only when CodeSpace's own Agent registry advertises them.

The integration has source-level and JavaScript runtime regression tests. An Android APK build, real-device MCP handshake, live OpenCode tool invocation, and end-to-end permission-dialog test still require a device build/install and must not be represented as completed here.
