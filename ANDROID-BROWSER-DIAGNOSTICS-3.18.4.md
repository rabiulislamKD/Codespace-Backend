# Android browser diagnostics and upload — CodeSpace 3.18.4

## Implemented

- Browser console capture through Android `WebChromeClient.onConsoleMessage`, with bounded history and incremental/all/clear reads. CDP Runtime/Log is authoritative for the attached tab; WebChromeClient fallback capture remains active on other tabs. Synthetic network-marker messages are hidden from the console view.
- Fetch and XMLHttpRequest request diagnostics injected after navigation. Captures method, URL, status, duration and network errors. WebView request callbacks also capture request starts and HTTP/network failures. When CDP is connected to a tab, this fallback is suppressed only for that tab so other tabs keep their diagnostics.
- Sensitive query parameters with names containing token, key, auth, secret or password are redacted.
- Browser workspace upload to `input[type=file]` or a caller-provided CSS selector through `DataTransfer` and `File`. Requires approval, Local workspace (app-private or SAF), 1–10 files, 10 MB per file and 20 MB combined. Bytes transfer in 32 KiB chunks under the WebView script-size limit. The operation stays bound to its originally selected WebView tab. SAF files are read through the persisted document-tree permission.
- DOM outline and a bounded accessibility-oriented semantic outline using ARIA labels, labelled-by references, labels, alt/title text, common implicit roles, values and state.
- Android debug builds enable WebView remote inspection (`chrome://inspect` when the device is attached with USB debugging enabled).
- A direct in-app CDP WebSocket transport connects to `webview_devtools_remote_<pid>` through Android's abstract local socket namespace. `browser_devtools action=enable` asks permission, enables WebView debugging for the current app process and attaches to the active browser page.
- CDP `Page`, `Runtime`, `Network` and `Log` domains are enabled at attach. The approved command action can send additional methods supported by the installed System WebView, including DOM and Accessibility domains.
- Network events include request/response headers, status and metadata, bounded request/response bodies when explicitly requested, and WebSocket create/handshake/frame/close events. Runtime console calls, exceptions and Log entries are also captured.

## Important boundaries

The app now has a programmatic CDP client for its own Android WebView; this is not a remote Chrome browser process. CDP domains and methods vary by the installed Android System WebView version. Response-body and WebSocket frame-payload capture are opt-in, separately approved and bounded to five response bodies per poll, 512 KiB per body and 2 MiB total per poll; frame payloads are truncated at 64 KiB. Binary response bodies are returned as base64-prefixed text. Sensitive credential header values and query parameters are redacted. Raw protocol commands require explicit approval. The DOM/ARIA accessibility outline remains a bounded DOM-derived fallback; use the CDP `Accessibility.getFullAXTree` command where supported for Chromium's internal accessibility tree. CDP capture is drained on the bridge worker, not while blocking the Android UI thread. Uploads do not bypass website file-input rules or bot checks.

## Security

- No privileged JavaScript interface is added to untrusted website pages.
- Upload file paths are canonicalized and confined to the app-private Local workspace.
- Uploads require explicit user approval before the native bridge call.
- File count and transfer sizes are bounded.
- Console and network buffers are capped; sensitive query parameter and credential-header values are redacted.
- Release builds keep WebView debugging disabled until the user approves a CDP connection. `browser_devtools action=disconnect` closes the socket and disables debugging again in release builds. Debug builds retain their normal debugging setting.
