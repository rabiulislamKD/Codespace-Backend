# Android WebView Chrome DevTools Protocol — CodeSpace 3.18.4

CodeSpace Android now has a direct CDP WebSocket client for the embedded Android WebView. It connects to the app process's `webview_devtools_remote_<pid>` abstract local socket, discovers page targets over the DevTools HTTP endpoint, validates the WebSocket upgrade, correlates command responses, and queues unsolicited protocol events.

## Agent actions

- `browser_devtools { action: "status" }` — report connection state.
- `browser_devtools { action: "targets" }` — list safe page target metadata.
- `browser_devtools { action: "enable" }` — enable WebView debugging and attach to the current page. The agent must obtain explicit user approval first.
- `browser_devtools { action: "command", method, params }` — issue a CDP command; every command requires approval.
- `browser_devtools { action: "events", limit, include_bodies }` — drain raw CDP events.
- `browser_devtools { action: "disconnect" }` — close the CDP socket and restore the build's default debugging flag.

## Domains enabled on attach

`Page`, `Runtime`, `Network`, and `Log`. The agent may send other CDP domain methods through the approved command action, including `DOM`, `Accessibility`, `Input`, `Performance`, `Emulation`, and `Target` methods supported by the installed Android System WebView version. `Accessibility.getFullAXTree` can provide the native Chromium accessibility tree where implemented by that WebView version.

## Captured telemetry

- `Network.requestWillBeSent`, `responseReceived`, `loadingFinished`, `loadingFailed`.
- Request and response headers, status, MIME type, protocol, remote IP, request method and URL.
- Bounded request post data and response body capture when requested. Each response body is limited to 512 KiB, with a 2 MiB aggregate budget and at most five body fetches per drain.
- WebSocket create/handshake/frame sent/frame received/closed events. Frame metadata is available by default; payloads require explicit body capture and are truncated at 64 KiB.
- Runtime console API calls, uncaught exceptions and Log domain entries.

Sensitive header values (Authorization, Cookie, Set-Cookie, API keys, token/secret headers) are redacted. URLs, including URL-bearing headers and embedded user-info, are sanitized before being returned. Query-string values are redacted by the existing diagnostic URL sanitizer. Response bodies and WebSocket frame payloads can contain application data or secrets; payload capture is opt-in, bounded, and triggers a second native approval prompt. The app's agent tool displays captured content to the model, so use it only on pages and accounts the user authorizes. CDP is the authoritative network/console source while connected; the WebView callback/fetch/XHR fallback is suppressed only for the attached tab, leaving other tabs on the bounded fallback path.

## Security and limitations

WebView debugging is off by default in release builds. `enable` turns it on only after the CodeSpace permission prompt. Disconnect closes the socket and turns debugging back off for release builds; debug builds retain the normal debug flag. Do not leave the DevTools socket enabled longer than needed. Android WebView/CDP domains vary with the installed System WebView version. This transport handles standard text CDP frames and ping/pong; it does not promise every experimental CDP domain or every browser-version extension. Binary response bodies are returned as base64-prefixed text. Large bodies and headers are bounded. This is a local WebView CDP connection, not a remote Chrome DevTools server or a full Chrome browser process.

## Verification

Run `node verify-android-browser-devtools.cjs` from this project root. Static checks validate the transport, domains, event capture, bounds, redaction, permission gate and Local bridge routes. Android SDK/Gradle compilation and on-device WebView socket testing are still required before release acceptance.
