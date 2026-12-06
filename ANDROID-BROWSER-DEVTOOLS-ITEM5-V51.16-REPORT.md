# CodeSpace Android — Item 5: Browser DevTools audit and repair

**Baseline:** CodeSpace Android v51.16 (`3.19.1-android-v51.16`, versionCode `31886`)
**Scope:** Android WebView browser and DevTools only
**Status:** Source implementation and source verification complete; Android device acceptance pending

## Result

The v51.16 baseline already contained a native Android WebView browser, bridge automation, a direct WebView Chrome DevTools Protocol (CDP) transport, network/console collectors, a DOM/ARIA accessibility outline, and Local/SAF file upload. This update audited that implementation, fixed integration and safety gaps, synchronized generated assets, and corrected stale repository verifier version fixtures. It does not claim full desktop Chrome, Playwright, or universal CDP parity.

## Changes made

### CDP target and lifecycle correctness

- CDP attaches to the active WebView target only when its URL matches the selected browser URL uniquely. A one-page fallback is permitted only when no active URL was supplied; a URL mismatch now fails rather than attaching to a different page.
- The session keeps a weak reference to the exact WebView it attached to. WebView callback fallback suppression is limited to that tab; other tabs continue using their fallback diagnostics.
- Closing all browser tabs detaches CDP on a worker thread. The close worker does not turn off WebView debugging if a new CDP connection has already been established.
- Diagnostics drain CDP away from Android's UI thread.

### Diagnostics and data protection

- CDP remains the authoritative network/console source for its attached tab, avoiding duplicate WebView/fetch/XHR network rows and duplicate console entries. Synthetic fetch/XHR marker records are excluded from console output.
- Network and console cursoring uses monotonically increasing sequence numbers rather than wall-clock milliseconds.
- URL, URL-bearing-header, and credential-header sanitization is shared by CDP and Android diagnostics. Redaction includes API keys, session identifiers, CSRF/XSRF values, nonce values, tokens, authorization, secrets, passwords and related credential names.
- Request/response bodies and WebSocket frame payloads are omitted by default. Enabling payload capture requires a separate native approval. Limits remain bounded: up to five response bodies per drain, 512 KiB per body, 2 MiB aggregate response-body budget, and 64 KiB per WebSocket frame payload.
- Event-queue drops are counted and pending request metadata is cleared when the CDP session disconnects.

### Upload reliability and memory use

- Android Local and SAF file uploads stream from their native input streams in 32 KiB chunks rather than loading an entire file into a second native byte array.
- Each file is limited to 10 MiB, the combined transfer to 20 MiB, and the file count to 1–10. Local paths are canonicalized and confined to the workspace; SAF files are resolved through the selected document tree.
- The operation stays bound to the WebView selected when upload begins, even if the user switches tabs during transfer.
- Page-side Base64 chunk references are released incrementally while assembling the bounded File object. Failure cleanup removes the page-side upload session.
- Both the agent approval and native upload approval remain in place. Website file-input restrictions and validation still apply.

### Bridge compatibility and documentation

- Android browser bridge calls refuse the blocking synchronous JavaScript-interface fallback on older app builds. The synchronous fallback could deadlock because browser tools wait for `evaluateJavascript()` on the same WebView JavaScript thread. Non-browser Local API calls retain their existing compatibility fallback.
- Browser capability, diagnostics, CDP and feature-parity documentation now reflects the implemented Android paths and their actual limits.
- Nine old repository verifier fixtures that still expected v51.13/versionCode 31883 now validate the supplied v51.16/versionCode 31886 baseline. No app release metadata was advanced by this item-5 patch.

## Current Android capability boundaries

- Android supports a native WebView CDP transport for the app's embedded browser, not a separate remote Chrome process.
- `Page`, `Runtime`, `Network` and `Log` are enabled on attach. Additional CDP methods, including the native Accessibility tree query, depend on the installed Android System WebView version.
- The built-in accessibility result is a bounded DOM/ARIA semantic outline. `Accessibility.getFullAXTree` is available through CDP where that WebView implements it; this does not guarantee desktop accessibility parity.
- Network diagnostics use CDP for the attached tab and WebView/fetch/XHR fallback for other tabs. The fallback is not equivalent to complete browser network interception.
- CDP experimental domains, every desktop DevTools panel, Playwright APIs, and universal real-site support are not claimed.

## Verification performed

| Check | Result |
|---|---:|
| `verify-android-browser-devtools.cjs` | **49/49 passed** |
| `verify-android-browser-agent.cjs` | **12/12 passed** |
| `verify-android-agent-bridge.cjs` | **19/19 passed** |
| Focused browser bridge, queue guard and bundle synchronization Node tests | **13/13 passed** |
| All root `verify-*.cjs` scripts | **51/51 passed** |
| Changed JavaScript source/test syntax checks | Passed |
| Desktop/Android generated JS bundle size | **1,092,285 bytes each** |
| Desktop/Android generated bundle parity | Byte-identical |
| Android manifest module copies | Build script synchronized 35 source assets |
| Source archive integrity | Verified after ZIP creation |

The complete project Node suite was attempted earlier but did not finish within the 240-second runner limit; output had reached approximately test 559. This is not reported as a full-suite pass.

## Not performed / acceptance still required

This environment has no Gradle executable, Gradle wrapper, Android SDK, `ANDROID_HOME`, or `ANDROID_SDK_ROOT`. Therefore:

- No Kotlin Android SDK compile or Gradle build was performed.
- No APK was assembled, signed or installed.
- No physical Android device or installed System WebView was exercised.
- No live web-site upload, live network interception, DevTools socket, or native Accessibility tree interoperability test was performed.

After building the APK on an Android SDK-equipped machine, test on the target phone: attach/detach CDP on different tabs, verify it refuses an ambiguous/mismatching target, inspect console/network rows without duplicates, confirm secrets are redacted, explicitly approve and inspect bounded bodies, upload a Local file and a SAF file, test a large near-limit file, reject over-limit files, inspect the DOM/ARIA outline and (if supported) `Accessibility.getFullAXTree`, then close all tabs and confirm the CDP socket detaches.

**Conclusion:** Item 5 is source-implemented and source-checked. Mark Android device acceptance as pending; do not describe the browser as full desktop DevTools parity or the APK as device-certified.
