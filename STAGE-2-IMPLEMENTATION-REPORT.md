# CodeSpace Android 3.18.4 — Stage 2 implementation report

## Source changes in this package

- Added `settings.gradle` and `gradle.properties` so AndroidIDE-Rv2 / Android Studio can import the project as a standard Gradle Android application.
- Added a Render configuration dialog for an HTTPS Agent Server URL and bearer token. Credentials are saved in Android app-private SharedPreferences, not committed to source. The connection test uses `POST /info`, a 10-second connect timeout, a 15-second read timeout and a bounded response.
- On CodeSpace UI startup and sandbox selection, the native shell seeds the existing CodeSpace `agent3.local` bridge configuration. Render and Auto (when Render is configured) use the existing Agent Server API over HTTPS/CORS. Local mode routes through a native Android API adapter and never silently falls back to Render.
- Added persistent browser tab URL/active-tab state, maximum eight tabs, multi-file SAF selection (up to 20 selected files), SAF downloads with cookies and a 100 MB cap, and screenshot save with a 16-megapixel cap.
- Added browser-control input bounds and kept the JavaScript interface on the trusted bundled CodeSpace WebView, not the external browsing WebViews.
- Added the first native Local Agent API adapter: `/info`, `/workspace/dirs`, `/fs/list`, `/fs/read`, `/fs/write`, `/fs/mkdir`, `/fs/delete` and `/fs/rename`. File writes, folder creation, deletes and moves require a visible approval dialog. Text writes are capped at 1 MB, workspace storage at 250 MB, reads at 1 MB, and paths are canonicalized under app-private storage. Unsupported endpoints return an explicit 501 instead of silently using Render. The small command allowlist still does not expose arbitrary shell access.
- CAPTCHA and Cloudflare pages remain ordinary WebView pages for manual interaction. No bypass behavior is present.

## Verification actually performed

- Existing CodeSpace Node tests: 106 passed, 0 failed before adding the Android Local bridge tests; the complete suite now contains 109 tests (see current run below).
- Android Local bridge client tests: 3 passed (native dispatch, explicit unsupported-route error, pre-aborted request).
- 3.18.4 bug-fix verifier: 9 passed.
- Marketplace compatibility: 23 passed.
- Marketplace server integration: 10 passed.
- VS Code Node extension host: 58 passed.
- Existing web bundle rebuilt successfully.
- Android manifest and style XML parsed successfully.
- Android source feature assertions: 14/14 passed; Android Local bridge client assertions: 2/2 passed.
- Kotlin compiler was invoked as a parser check: no Kotlin parser/syntax errors were reported, but Android framework and `org.json` references remain unresolved because there is no Android SDK/android.jar. No Gradle Android compilation occurred.

## Explicitly not complete / not tested

- No APK was built, signed, installed or run. This environment has no Android SDK Platform 35, Android Build Tools, Gradle executable/wrapper or emulator/device.
- Live Render connection was not tested; the user must supply their own Render URL and API token in the app. The deployed service must expose the matching Agent Server routes and allow the WebView's CORS requests.
- The Android Local mode is a restricted native workspace/file API and small command allowlist, not a full port of `agent-server.js`. It does not yet provide complete terminal/PTY, Git, OpenCode, extension host, local AI model runtime or all CodeSpace tools.
- Auto chooses configured Render when available; otherwise the native Local workspace remains available but full agent-tool protocol parity is not present. It does not merge or synchronize the two workspaces.
- Native browser DOM control methods are exposed to the bundled trusted CodeSpace UI. Full tool-by-tool integration with the existing browser agent is still pending.
- SAF file selection is implemented for web file inputs; a SAF tree-backed project workspace provider is still pending.

## Build prerequisites and command

- JDK 17 (JDK 21 may also work with a compatible Gradle distribution).
- Gradle 8.9.
- Android Gradle Plugin 8.7.3 and Kotlin Android plugin 2.0.21 (declared in root `build.gradle`).
- Android SDK Platform 35 and Android Build Tools 35.x.

From this project directory, in AndroidIDE-Rv2 or another configured Android Gradle environment:

```bash
gradle :app:assembleDebug
```

Expected output only after a successful build:

`app/build/outputs/apk/debug/app-debug.apk`

## Stage 3 — native Local Agent API adapter

- CodeSpace `bcall()` now detects the Android Local bridge URL and invokes the trusted native JavaScript interface instead of issuing a network request. The local bridge is enabled by default when Local is selected; Render and Auto-with-Render continue to use the existing HTTP bridge.
- The native adapter implements workspace metadata and a confined file API for listing, reading, writing, creating folders, deleting and renaming/moving files. Mutating operations require an Android confirmation dialog. Absolute workspace paths are accepted only when their canonical target remains inside the app-private workspace.
- Unsupported routes return an explicit `501` message identifying the unavailable Local endpoint. This makes partial Local support visible rather than silently routing local work to Render.
- Added three automated tests for Local dispatch, unsupported routes and aborted requests.
- Project version label is now `3.18.4-android-preview.4`.

### Stage 3 remaining gaps

The adapter is deliberately a small first slice, not the full Agent Server. Preview 7 adds native streaming transport for configured provider POST requests, but this is not a general native Agent Server streaming API. The Local adapter still does not implement `/run` as a general shell, PTY/terminal sessions, Git, OpenCode, skills, extension host, background tasks, checkpoints, the full browser-agent route protocol, or a local model runtime. The native app still has not been compiled or run on a device.

## Preview 7 — native provider streaming transport

Added an Android-only native HTTP POST adapter for AI provider requests. Kotlin `HttpURLConnection` performs the request off the UI thread and emits response headers, Base64-encoded incremental byte chunks, completion, cancellation, or errors to the bundled CodeSpace WebView. The JavaScript adapter reconstructs a `Response` backed by a `ReadableStream`, so the existing shared SSE parser continues to handle provider deltas and tool calls. AbortSignal is wired through to disconnect the native connection.

Security and resource limits: HTTPS for remote providers; HTTP restricted to localhost/loopback; automatic redirects disabled; 12 MB request body; 30-second connect timeout; 5-minute read timeout; four concurrent worker threads; hop-by-hop/host/content-length request headers ignored. The app does not persist provider credentials in this transport.

Verification: 119 npm tests pass; focused native-stream regression tests pass; Android Local API checks now include streaming checks. Existing 3.18.4 fix, Marketplace, Marketplace server and Node extension-host verifications also pass. This does not establish runtime connectivity on a physical Android device. APK compilation remains unverified due missing Android SDK/Gradle in this environment.


## Stage 4 — interactive native PTY terminal (current source update)

- Replaced the pipe-only interactive terminal path with Android bionic `forkpty()` through a JNI bridge. The shell receives a controlling PTY and runs `/system/bin/sh -i`; the terminal can send text/control sequences, resize the kernel TTY window, poll incremental output and stop the child process group.
- The native terminal adapter is available through `/term/start`, `/term/read`, `/term/write`, `/term/resize`, `/term/stop`, `/term/close`, `/term/kill` and `/term/list`. The existing `/run` endpoint remains non-interactive.
- xterm.js 5.5.0 and its fit addon are pinned by SHA-512 in Gradle, downloaded at build time, verified, and copied into APK assets. Local mode uses the packaged assets and polling; it does not require an external CDN. Third-party license text is included in the generated APK assets.
- PTY start requires native approval, uses a canonical app-private Local workspace working directory, permits only Android `/system/bin/sh`, caps active sessions at eight, bounds input/output and dimensions, and stops child processes on explicit shutdown or parent death. It runs as the Android app UID, not as root and not in a separate OS-level filesystem sandbox. SAF folders cannot be PTY working directories. Node/Python REPL integration and persistent terminal sessions remain unsupported.
- Verification: `verify-android-pty.cjs` 27/27, `verify-android-terminal.cjs` 18/18, host C++ syntax check passed, and bundled JS syntax checks passed. Android NDK/Gradle compilation and physical-device terminal acceptance remain outstanding.
