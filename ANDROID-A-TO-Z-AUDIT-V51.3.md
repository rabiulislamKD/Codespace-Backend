# CodeSpace Android A-to-Z Source Audit — v51.3

**Audit date:** 2026-12-05  
**Package identity:** `3.19.1-android-v51.3` (`versionCode 31873`)  
**Baseline supplied:** v51.1 source ZIP, with the previously added v51.2 live-stream-render patch  
**Scope:** Android Kotlin/Java source, canonical browser modules, generated desktop and Android bundles, runtime/bridge routes, UWB transport, tests, build scripts, and current capability/status documentation.

## Executive result

The source has received a broad source-level audit and targeted repairs. Two reproducible integration/build defects were fixed in addition to retaining the v51.2 visible AI-stream rendering work:

1. The UWB browser connector was not registered as a browser global for the app's client path. Its request timeout handles were not cleared on successful response or cancellation, and connection failure before `onopen` could leave the shared connection promise unresolved. A stalled handshake also had no bounded client-side timeout.
2. The browser bundle pipeline did not enforce the source manifest and did not synchronize all Android per-module copies or the desktop relative-import target for UWB. This allowed stale Android module files to coexist with a current generated `app.js`.

These are fixed in the v51.3 source. The source-level regression suite is green. **This is not an APK release certification:** no Android Gradle build, APK installation, UWB server session, or live device acceptance was possible in this environment.

## Source inventory inspected

- 32 numbered browser source modules, including `99-pwa-install.js`.
- One separately loaded UWB connector module (`uwb-connector.js`). The ordered Android asset synchronization therefore covers 33 source assets.
- 37 Kotlin and 2 Java files under the Android app source tree.
- 214 explicit literal route-dispatch labels in `MainActivity.kt`. This is an inventory count, not a feature count or parity percentage.
- 80 top-level Node test files; the final suite contains 698 individual tests including subtests.
- 42 top-level `verify-*.cjs` repository verification scripts.
- Executable source scan found no unresolved `TODO`, `FIXME`, `XXX`, or `UNIMPLEMENTED` markers in the inspected Kotlin/Java/JS source. `UWBProtocol.NOT_IMPLEMENTED` is a protocol error-code constant, not an unfinished marker.

## Feature-by-feature status

“Source covered” means the code path exists and is covered by static, unit, or source integration checks. It does not mean that every Android runtime workflow was exercised on a device.

| Area | v51.3 audit status | Remaining qualification |
|---|---|---|
| Built-in AI chat and provider adapters | Source present; streaming adapters and chat flow retained | A real authenticated provider response and first-token timing still require the installed APK/device. |
| Live response rendering | Source fix present; focused renderer tests retained | First visible text should paint immediately, later paints are coalesced to about 25 fps; actual provider-to-WebView timing remains device-unverified. |
| Reasoning/private context handling | Provisional renderer filters `<think>` and internal context; persistent messages use the normal sanitized render path | Device-level privacy/visual acceptance still required. |
| Agent tools, approvals and multi-agent orchestration | Source paths and route verifiers present | Full parity and every tool/backend combination are not certified by source tests. |
| Sessions, project memory, checkpoints and recovery | Native source routes and tests present | Lifecycle, backup/restore and interrupted-app behavior require device checks. |
| Local and SAF workspaces | Android Local and bounded SAF DocumentFile paths present | SAF cross-folder moves and some SAF-only services remain intentionally unavailable. |
| Editor and file operations | Editor, explorer, search, history, checkpoints and rename planning present | Workspace edit application and advanced semantic editor operations are partial. |
| Terminal, PTY and shell controls | Inline terminal, PTY and control paths present; source verifiers pass | Device-specific PTY build/ABI and shell/Bash availability require a real APK/device. Bash is not guaranteed; `/system/bin/sh` is the fallback. |
| Node.js runtime and packages | Node Mobile/JNI and constrained registry installer are present | This is not full npm; detached processes and native add-ons are restricted; Node child-runner packaging needs device verification. |
| Python runtime and packages | Chaquopy and constrained pure-wheel installer are present | This is not full pip; source/native wheels and general native package builds are unsupported. |
| Git | JGit for app-private Local; audited Termux Git bridge for persisted live SAF folders | SAF bridge blocks remote fetch/pull/push and dangerous Git options; linked worktrees and SSH remotes are not supported. |
| OpenCode CLI | Termux CLI route, session/model handling, native auth detection and CodeSpace MCP gateway source present | OpenCode authentication and real model/tool runs must be tested on the device; this is separate from the built-in CodeSpace provider. |
| UWB WebSocket connector | v51.3 fixed and regression-tested | Real server authentication, filesystem RPC interoperability and reconnect behavior still require device/server testing. |
| Browser and DevTools | WebView tabs and selected browser automation methods exist | Network/console/accessibility/upload/CDP parity and broad real-site acceptance remain partial/unverified. |
| Language servers | LSP host/client and baseline setup for JS/TS, Python, HTML/CSS/SCSS/JSON exist | Language server packages are not bundled; semantic tokens, wider language coverage and complete workspace-edit/code-action application are incomplete. |
| Node debugger | Editor-integrated Node inspector/DAP-compatible path exists | Not a standalone/full VS Code DAP adapter; external interoperability, source maps, worker threads, restart/terminate and `setVariable` are incomplete or unverified. |
| Marketplace and extensions | Marketplace UI/source and constrained Node package installation are present | Android-compatible VS Code extension host and extension WebView APIs are not implemented. Marketplace visibility does not mean arbitrary extensions can execute. |
| Skills, MCP, SQLite and web crawl | Native source routes and constrained/approval-gated service paths exist | SAF SQLite and SAF MCP stdio are unavailable; MCP is a client transport, not a complete extension host. Crawler DNS/socket pinning is not a hardened SSRF boundary. |
| Task Center, diagnostics and audit | Persisted task and retry/cancel paths are present | Real Android background lifecycle and process interruption require device verification. |
| Security/process isolation | Approval gates, path constraints, bounded operations and credential hygiene exist | Processes run under the Android app UID; this is not containerization or a strict OS-level sandbox. |

## Repairs applied in v51.3

### 1. UWB connector lifecycle

- Registers `window.UWBConnector` when loaded as a classic browser script, while retaining CommonJS export compatibility for tests/native tooling.
- Desktop and Android HTML now preload `js/uwb-connector.js` before `js/app.js`, avoiding a dependency on browser dynamic-import support for local `file://` assets. The dynamic import fallback remains available.
- RPC requests now use one settlement path that clears the 60-second timeout and removes AbortSignal listeners on success, RPC error, abort, send failure, socket close or disconnect.
- A socket closing before `onopen` rejects the connection promise; a subsequent call can retry.
- The connection handshake now has a 20-second timeout, and the timeout/reconnect timers are cleared on settlement or explicit disconnect.
- Reconnect callbacks consume rejections safely rather than leaving unhandled promise rejections.
- `uwbCall()` resets the shared connection promise after either resolution or rejection, so an old resolved promise cannot mask a later socket close.

### 2. Deterministic bundle generation and parity

- `build-android-web-bundle.cjs` now reads `src-js/manifest.json` instead of independently scanning an incomplete list.
- It validates that the manifest's ordered numbered-module list matches the actual source inventory.
- It regenerates identical desktop and Android `app.js` bundles from canonical modules.
- It copies each declared module to Android assets and copies `uwb-connector.js` to both desktop and Android relative-import locations.
- It keeps xterm package staging in Gradle: `prepareTerminalAssets` downloads pinned packages and verifies SHA-512 integrity before Android packaging. The local source bundler reports missing npm package assets, but the Gradle task is the approved packaging path.

### 3. Release and regression maintenance

- Android metadata bumped to `3.19.1-android-v51.3`, versionCode `31873`.
- Historical source verifiers were corrected where they expected v47.7/v49.0/v51.1 metadata or predated the current native PTY runtime, MCP overlay, or native-PTY route.
- The Termux command test now asserts the current bounded 200 ms cancellation/deadline polling behavior rather than the superseded single `latch.await(timeoutMs)` implementation.
- The Phase 26 UI/source fixture was refreshed to include the intentional UWB desktop import target and current synchronized browser assets.
- Capability documentation was corrected: SAF Git is no longer described as wholly unsupported; it is partially supported through the audited Termux Git bridge, with documented command restrictions.

## Verification results

- Core Node tests: **696 passed, 0 failed, 2 skipped** (698 total) on the final full-suite run after bundle regeneration.
- Focused UWB and browser-bundle checks after the final UWB timeout change: **8 passed, 0 failed**.
- Repository verifier scripts: **42/42 passed** on the final source after the UWB handshake-timeout and HTML preload changes.
- JavaScript syntax: all canonical `src-js` modules, desktop and Android app bundles, desktop and Android UWB connector copies, and the bundle builder passed `node --check` on the final source.
- Desktop/Android app bundles are byte-identical; the canonical UWB connector matches both desktop and Android UWB targets.

## Build and device verification limits

The environment has Java/JDK 21 and Node.js, but no Gradle executable, no `gradlew`/Gradle wrapper in the supplied tree, no `ANDROID_HOME`/`ANDROID_SDK_ROOT`, and no Android SDK platform/build-tools. Consequently:

- No Android APK was assembled, signed, installed or launched.
- No physical-device AI streaming timing, CPU/memory profiling, PTY validation or UWB server session was performed.
- The two Android-runtime-only Node tests remain skipped outside an ARM64 Android runtime.
- A real build still needs the project's approved Gradle/SDK/NDK setup and network access for integrity-pinned build prerequisites such as xterm and Node Mobile assets.

## Release decision

v51.3 is a repaired and regression-tested **source package**, not a certified APK. It fixes the confirmed UWB lifecycle and browser-bundle synchronization defects and retains the visible AI streaming fix. It does **not** close the intentionally documented parity gaps in full npm/pip, Android VS Code extensions, full DAP/LSP/DevTools parity, SAF service coverage or OS-level sandbox isolation. Do not describe the app as “all features complete” until the missing capabilities are implemented and the device acceptance matrix passes.
