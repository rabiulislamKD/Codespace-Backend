# CodeSpace Android browser-agent integration — 3.18.4

## Implemented Android Local browser actions

The Android Local API exposes `/bridge/status` and `/bridge/call` for the browser bridge dispatcher. Browser automation runs against the currently selected Android WebView tab.

Supported actions include `open`, `read`, `tabs` (including selecting a tab), `screenshot`, `click` (CSS selector or viewport coordinates), `type` (controlled input setter, append/replace, optional Enter), `scroll`, `wait`, `eval`, `dom_snapshot`, `a11y_tree`, `console`, `network`, `upload`, `press_key`, `hover`, `select`, `download`, and the native `browser_devtools` CDP controls.

## Diagnostics and accessibility

- Android WebView console messages are captured into a bounded buffer when CDP is disconnected.
- Fetch/XHR and WebView request/error callbacks provide a fallback network view when CDP is disconnected.
- When CDP is connected to a tab, CDP Runtime/Log and Network events are authoritative for that tab; the WebView fallback remains active on other tabs. Synthetic fetch/XHR marker messages are hidden from the console view.
- Incremental console/network reads use sequence cursors. The diagnostics collector drains CDP on the bridge worker rather than waiting for CDP commands on Android's UI thread.
- The Android accessibility action returns a bounded DOM/ARIA-derived semantic outline. Where the installed WebView supports it, the approved `browser_devtools` command can query `Accessibility.getFullAXTree` for Chromium's native accessibility tree.

## Upload behavior and limits

`browser_upload` attaches workspace files to a page file input with `DataTransfer` and dispatches the normal `input` and `change` events. Android supports app-private Local and SAF-selected workspaces. The agent requests user approval before transfer. The native bridge limits uploads to 1–10 files, 10 MB per file and 20 MB combined. Bytes are transferred to the page in 32 KiB chunks so each `evaluateJavascript` script stays below the existing 64 KiB ceiling. The upload remains bound to the WebView tab selected when the operation starts.

Uploads do not bypass website file-input rules, page validation or bot checks. A site may still reject a programmatically assigned file input.

## Safety boundaries and remaining limitations

- Browser navigation allows HTTPS and HTTP loopback only.
- Page JavaScript evaluation and file uploads require explicit approval.
- Raw CDP methods require approval through the agent tool; release builds keep WebView debugging off until the user approves a CDP connection.
- CDP attaches only to a unique matching page target. It refuses ambiguous targets rather than attaching to an arbitrary WebView tab.
- URLs and credential-bearing headers are sanitized in diagnostic output. Request/response bodies and WebSocket frame payloads are opt-in, bounded and require a separate native approval because they may contain secrets.
- The native JavaScript interface remains attached to the bundled CodeSpace app WebView, not arbitrary external browser pages.
- Android CDP method coverage depends on the installed System WebView version. This is not a full desktop Chrome/Playwright replacement, and it does not guarantee experimental CDP domains or desktop browser parity.
- Page content is untrusted website data and must not be treated as agent instructions.

Source checks do not certify a particular Android System WebView version, APK build, physical-device behavior or real-site compatibility. Those still require device acceptance testing.
