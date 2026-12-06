# CodeSpace Android — Local language services (3.18.4)

## Implemented host and transports

Android Local provides a bounded LSP process and JSON-RPC stdio transport. The supervisor:

- starts direct executables from `.codespace-tools/bin/` without invoking a shell;
- also supports JavaScript language servers installed in the Local workspace by setting `executable` to the exact string `node`; this launches the packaged Android Node 24 runner and a workspace-contained `.js`, `.cjs`, `.mjs` or Node-shebang entrypoint;
- keeps stdout reserved for LSP frames and captures stderr separately;
- parses `Content-Length` frames by UTF-8 byte count, bounds headers/messages/queues, and rejects malformed or oversized frames;
- sends JSON-RPC 2.0 requests and notifications, assigns request IDs, correlates responses, and exposes server notifications through a bounded read queue;
- caches `textDocument/publishDiagnostics` by document URI and the editor client consumes them through a per-session inbound-message pump;
- answers common server-to-client requests for workspace configuration/folders, dynamic capability registration and progress creation; unsupported command execution and automatic workspace edits are explicitly rejected;
- handles initialize/initialized and document open/change/save/close notifications;
- exposes completion, hover, definition, references and document-symbol request routes;
- limits sessions to four running servers, 32 retained session records, 100 open documents per server, 256 KB per protocol message, 1 MB queued messages, and bounded stderr output;
- stops child processes when the Android Activity is destroyed.

Node-based LSP entrypoints must be regular JavaScript files inside the Local workspace; npm `.bin` shell shims are intentionally rejected. The Node runner executes under the CodeSpace app UID and is not an OS-level sandbox.

## Install and configure the baseline

In the editor's **Debug** panel, open **Language Servers** and tap **Install baseline**. After native approval, CodeSpace installs `typescript-language-server`, `typescript`, `pyright` and `vscode-langservers-extracted` from the official npm registry. It reads each package's `package.json` `bin` map, validates the resolved JavaScript entrypoint and writes `.codespace-tools/lsp.json` atomically. The setup adds JavaScript, TypeScript, Python, HTML, CSS, SCSS and JSON entries. Existing custom language entries are preserved. npm lifecycle scripts remain disabled; native add-ons and peer-conflict resolution are not supported by the constrained package manager.

To configure manually, create `/.codespace-tools/lsp.json` in the app-private Local workspace. For a Node-based server installed by the built-in npm package manager, point `args[0]` at the package's real JavaScript entrypoint (not its shell shim):

```json
{
  "servers": [
    {
      "language": "typescript",
      "executable": "node",
      "args": ["node_modules/typescript-language-server/lib/cli.mjs", "--stdio"]
    },
    {
      "language": "python",
      "executable": "node",
      "args": ["node_modules/pyright/langserver.index.js", "--stdio"]
    },
    {
      "language": "json",
      "executable": "node",
      "args": ["node_modules/vscode-langservers-extracted/bin/vscode-json-language-server", "--stdio"]
    }
  ]
}
```

The exact entrypoint path can vary by server package version. The baseline setup inspects the installed package's `package.json` `bin` mapping at setup time and validates each target file. The `vscode-langservers-extracted` package publishes HTML/CSS/JSON language-server commands, while `typescript-language-server` provides the TypeScript/JavaScript LSP integration. `node_modules/.bin/*` launchers are package-manager shims and should not be used as `args[0]`. See the [vscode-langservers-extracted package](https://www.npmjs.com/package/vscode-langservers-extracted) and [typescript-language-server package](https://www.npmjs.com/package/typescript-language-server).

Direct native/executable language servers remain supported with `executable` set to an executable file under `.codespace-tools/bin/` and their arguments in `args`.

Supported editor language IDs include JavaScript, TypeScript, Python, Kotlin, Java, JSON, HTML, CSS/SCSS, Go, Rust, PHP, C/C++, C#, Ruby, shell, YAML and Markdown. A configured server is only started when a matching file is opened, and Android asks for permission before launching it. The built-in package manager can install npm packages, but no LSP server packages are bundled by this source archive.

## Native API routes

- `POST /lsp/list`, `/lsp/status`, `/lsp/start`, `/lsp/autostart`, `/lsp/stop`
- `POST /lsp/initialize`, `/lsp/initialized`, `/lsp/send`, `/lsp/request`, `/lsp/notify`
- `POST /lsp/read`, `/lsp/response`, `/lsp/diagnostics`
- `POST /lsp/document/open`, `/lsp/document/change`, `/lsp/document/save`, `/lsp/document/close`
- `POST /lsp/completion`, `/lsp/hover`, `/lsp/definition`, `/lsp/references`, `/lsp/document-symbols`

Both `/lsp/autostart` and `/lsp/start` require native permission. JSON-RPC requests return a request ID; poll `/lsp/response` for the matching response. `/lsp/read` returns notifications and all inbound frames; the editor runs a bounded per-session pump to service supported server-originated requests and surface diagnostics. Workspace edits and command execution are never applied or run automatically.

## Remaining boundaries

- No language-server package is bundled or preinstalled. The editor offers an approval-gated baseline npm setup for JavaScript/TypeScript, Python, HTML, CSS/SCSS and JSON. Additional languages still require a compatible package/binary and manual configuration.
- The host supports stdio LSP transport through direct native executables or the bundled Node runner, not a DAP adapter, breakpoint UI, stepping, variable inspection, or Node Inspector attachment UI.
- SAF workspaces remain file-only for process execution; language servers require the app-private Local workspace.
- Processes execute under the CodeSpace Android app UID. This is not an OS-level sandbox; only run trusted language-server packages and project code.
- Android Gradle compilation and physical-device behavior remain unverified until built and installed with Android SDK/NDK dependencies.

## Bounded crash recovery (Android v51.9)

The Android language-server host exposes `stopRequested` in session status. An explicit stop is not treated as a crash. Unexpected child exits, protocol-session failures and initialization failures are recorded by the existing WebView LSP client.

Recovery is demand-driven and remains behind the existing native start approval. A later editor action may retry after these delays: 1 second after the first failure, 5 seconds after the next failed restart, and 15 seconds after the following failed restart. At most three restart attempts are allowed in a rolling ten-minute window. Further starts are paused until an attempt expires from that window. A server that remains healthy for 60 seconds clears the accumulated retry budget.

This does not run an unattended background restart loop. If an editor action arrives during a cooldown, CodeSpace reports the remaining wait and does not start a process at that time. Dead-session document, version, snapshot and initialization caches are cleared so the next successful session can reopen the current document.

No new library or package dependency was introduced for this behavior.


## Protocol-correct shutdown (Android v51.10)

A session is marked initialized only after the native host successfully sends the `initialized` notification. When an initialized server is stopped, the host sends a JSON-RPC `shutdown` request, waits up to 700 ms for its correlated response, sends the `exit` notification, closes stdin and waits up to 600 ms for process exit. If the response does not arrive, the host does not send `exit` out of order; it falls back to process termination. Failed-to-initialize servers skip the LSP shutdown handshake because they have not entered the initialized lifecycle.

Normal editor requests are rejected once shutdown begins, and `/lsp/status` exposes both `stopping` and `processAlive` so the UI blocks a replacement start only while the old process is actually still alive. A historical stopped session does not permanently block a later intentional restart. If graceful exit fails, the host closes stdin, sends the normal termination signal, then force-kills after a bounded wait. Activity teardown stops the (at most four active) servers concurrently under one 1.2-second shared deadline. Already-dead processes retain their unexpected-exit classification for crash recovery.

No dependency was added or upgraded; this uses the existing JSON-RPC framing and Java process APIs.
