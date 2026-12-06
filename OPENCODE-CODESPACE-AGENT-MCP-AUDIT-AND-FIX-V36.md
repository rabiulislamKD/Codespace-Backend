# OpenCode ↔ CodeSpace Agent MCP deep audit — v36

## Verdict on the original v35 implementation

The original v35 package was not yet reliably compatible with the current OpenCode v2 MCP client. Inspection found several defects that could prevent tools from appearing, create stale server configuration, or make the CodeSpace UI appear out of sync after a tool succeeded.

1. The remote server was written at `mcp.codespace`; OpenCode v2 expects `mcp.servers.codespace`.
2. The server implemented the classic MCP `initialize` handshake but did not explicitly select the legacy protocol, while current OpenCode can probe for the newer 2026-07-28 revision.
3. The endpoint's temporary URL and token were passed to a process that could reuse OpenCode's shared background server. That server may not inherit the per-run environment/config. MCP-enabled runs now use `opencode run --standalone`.
4. Provider API keys were emitted using the retired `provider`/`apiKey` shape rather than the v2 `providers.<id>.settings.apiKey` shape.
5. The remote server did not explicitly disable Code Mode. Current OpenCode can otherwise wrap MCP tools instead of exposing each tool directly.
6. Active tool cancellation was placed behind the serialized queue, so it could not interrupt the tool currently holding that queue. The cancellation path now bypasses the queue and aborts the `AbortSignal` passed to the existing CodeSpace dispatcher.
7. The OpenCode MCP bridge called `execTool()` but skipped CodeSpace's normal `afterTool()` lifecycle. Explorer/editor/Git/browser refreshes could remain stale after an OpenCode tool operation. The bridge now runs the same post-tool hook and activity logger as CodeSpace's Agent.
8. One global negotiated protocol version could make concurrent clients interfere with each other. The endpoint is sessionless and now validates each request's version against the supported set without shared per-client protocol state.
9. The HTTP worker executor used an unbounded pending queue. It now bounds active workers and queued sockets, closing excess accepted sockets instead of retaining an unlimited queue.
10. Earlier tests were mainly source-pattern checks or a mocked JavaScript dispatcher. v36 adds an actual JavaScript bridge runtime test and a loopback TCP HTTP harness against the production Kotlin gateway source.

## v36 implementation

- Uses the current OpenCode v2 config shape: `mcp.servers.codespace`.
- Sets `type: remote`, `disabled: false`, `oauth: false`, `codemode: false`, and `protocol: legacy`.
- Uses the current MCP timeout object: startup 45 seconds, catalogue 60 seconds, execution 600 seconds.
- Injects the random 256-bit bearer token only through `CODESPACE_MCP_TOKEN` and `{env:CODESPACE_MCP_TOKEN}`; the token itself is not written into the MCP JSON config.
- Runs the MCP-enabled CLI with `--standalone`, while preserving the Termux executable, Termux `HOME`, selected workspace directory, OpenCode model ID, and native Termux auth/config when CodeSpace has no saved external keys.
- Uses the v2 `providers.<id>.settings.apiKey` path only for CodeSpace-saved external provider keys.
- Binds the MCP server to `127.0.0.1`; checks bearer auth and loopback Origin; bounds headers/body; accepts JSON POST requests; handles initialize, ping, tools/list, tools/call and cancellation notifications.
- Dynamically takes tool names, descriptions and schemas from CodeSpace `toolDefs()` and forwards calls through the existing `execTool()` permission/workspace path.
- Awaits CodeSpace capability refresh before creating the catalogue, excludes the internal `enable_tools` control, and exposes the tools currently available for the workspace/integrations.
- Restores the Agent toggle and selected tool groups after every call; forwards cancellation to the active tool signal; invokes `afterTool()` and `logActivity()` after operations.
- Bounds gateway worker concurrency and pending connection queue.
- Rebuilt the Android web bundle and synchronized the canonical JS module with the Android asset.

## Verification performed

| Suite | Result |
|---|---:|
| MCP config/protocol/source-integrity | 25/25 |
| Actual MCP bridge JavaScript runtime | 6/6 |
| Real loopback TCP HTTP protocol harness | 12/12 |
| OpenCode Termux parity | 31/31 |
| OpenCode session routing | 4/4 |
| OpenCode primary Termux route | 4/4 |
| OpenCode model discovery | 8/8 |
| OpenCode auth-state handling | 7/7 |
| Android terminal | 19/19 |
| Android Git | 25/25 |
| Android SAF execution | 41/41 |
| Workspace search behavior | 10/10 |
| Workspace search bounds | 15/15 |
| Browser bridge | 89/89 |
| **Total checks** | **296/296** |

The HTTP harness compiles and runs the production `AndroidOpenCodeMcpGateway.kt` against a small test-only `org.json` compatibility shim, then opens real TCP connections to its loopback HTTP listener. It verifies initialization/version negotiation, notifications, chunked POST, tool listing/calling, cancellation forwarding, bearer auth, Origin validation, content type, and GET behavior. It also verifies that two clients can use different supported protocol versions without changing each other's behavior.

The JavaScript runtime test executes the actual bridge IIFE and checks dynamic tool listing, argument fidelity into `execTool`, awaited refresh, cancellation of active and queued calls, post-tool UI lifecycle invocation, and restoration of Agent state.

The Android browser bundle was rebuilt from 32 source modules. JavaScript syntax checks passed, and the canonical module and Android asset are byte-identical.

## Not verified / remaining limits

- No full Android APK build was possible in this environment; a usable Android SDK/Gradle installation and project Gradle wrapper were not available.
- No physical-device run was performed.
- The installed Termux OpenCode v2.3.2 binary was not available here, so the app-generated config was not parsed by that exact binary and no real OpenCode MCP discovery/tool call was run against the phone's live WebView.
- The TCP harness uses a test-only JSON shim, not Android's platform `org.json` runtime.
- Cancellation is forwarded through `AbortSignal`; a specific tool can only stop immediately if its own implementation honors that signal.
- OpenCode receives the tools exposed by CodeSpace's Agent `toolDefs()` for the current workspace and enabled/connected device capabilities. It does not receive every UI control or permission by magic; features with no Agent tool definition remain unavailable through MCP.
- The current tool list is refreshed when OpenCode requests `tools/list`; the gateway does not currently emit `notifications/tools/list_changed` automatically when integrations change during an already-running session.

## Device acceptance test

After building/installing this source, open an Android Local workspace and send this read-only request in OpenCode mode:

```text
Use CodeSpace tools to list the current workspace files, read package.json if present,
check Git status, and report the available runtimes. Do not modify any files.
```

Then test one approved file edit and one browser action in a disposable project. Confirm that the CodeSpace Explorer/editor/Git or browser UI refreshes after the tool call. Capture OpenCode's `/mcp` or tool-discovery error and the CodeSpace runtime diagnostic if discovery fails; do not include API keys or tokens.
