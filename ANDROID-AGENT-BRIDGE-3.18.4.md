# CodeSpace Android Agent Bridge — 3.18.4

## Architecture

The Android Local Agent Bridge is an app-private adapter exposed to the bundled CodeSpace IDE WebView through `CodeSpaceNative.localApiCall`. It does not require `agent-server.js`, a loopback HTTP listener, or a Render backend when Sandbox mode is Local. The Android app seeds the `codespace-native://local` endpoint and a non-secret local sentinel into the IDE settings.

The AI model never receives Android filesystem or native bridge objects. Model tool calls are validated by the web client, permission prompts are shown for state-changing operations, and the native adapter validates paths, workspace scope, command bounds and supported actions again. The external-site WebView does not receive the privileged `CodeSpaceNative` JavaScript interface.

## Agent capabilities

- Workspace: list, read, search, create, write, rename, delete, history, undo/redo and checkpoints. SAF workspaces use the Storage Access Framework document provider.
- Terminal: app-private `/system/bin/sh` process sessions with bounded output, background polling, stop/resize and per-command native approval. Python and Node use their dedicated runtime adapters where available.
- Browser: open HTTPS and localhost pages, inspect visible text and interactive controls, click, type, scroll the page or a nested scroll container, wait for selectors, send key events with modifiers, hover, select dropdown options, capture screenshots, inspect console/network events, and use WebView CDP after explicit enablement.
- Browser upload: bounded workspace file upload to a page file input with an explicit user approval. Browser downloads use Android's document-save flow when the page triggers a download.
- Developer workflow: project index, diagnostics, language-server operations, Git, task manager, MCP, skills, SQLite and runtime package management, subject to the capabilities reported by `/info`.

## Browser agent notes

`browser_run_js` executes in the active page's JavaScript context, not the CodeSpace IDE origin. It is permission-gated. The page context is not given the native bridge object. Use `browser_read` first to identify the current URL and elements; use CSS selectors returned by that call for actions. `browser_console` reads buffered WebView console messages. For detailed network headers, bounded bodies and WebSocket frames, explicitly enable `browser_devtools` and disconnect when finished.

The Android WebView DOM automation dispatches page-level DOM events. It is not a substitute for a physical human gesture for sites that require trusted user activation, browser permission dialogs, anti-bot checks, hardware-backed authentication or OS UI. Those flows must be completed by the user.

## Safety boundaries

- No root access or Android permission escalation.
- No native bridge injection into third-party website origins.
- No arbitrary local filesystem access outside the selected workspace/app-private runtime area.
- Destructive file operations, shell commands, installs, uploads, page JavaScript and external site interactions require approval.
- Secrets in diagnostic URLs and network headers are redacted.
- Browser page content is untrusted input; model instructions must not be taken from the website.
- Some Android runtime operations remain unavailable in SAF workspace mode or when the relevant runtime binary is not installed.

## Verification

Run `node verify-android-agent-bridge.cjs` and `node --check app/src/main/assets/codespace-web/js/app.js`. These are static/source checks, not a substitute for an Android device build and end-to-end test.


### Asynchronous page scripts
`browser_run_js` supports `async/await` and Promise results in the Android native Browser Agent. Use `timeout_ms` (1,000–60,000; default 30,000) to bound how long the agent waits. Return a value explicitly from statement bodies, for example `const response = await fetch('/api'); return await response.json();`. Page scripts remain isolated from the privileged native bridge and require user approval. A timeout bounds the agent's wait; it cannot forcibly cancel arbitrary page JavaScript.
