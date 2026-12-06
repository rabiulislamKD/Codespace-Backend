# CodeSpace Android — native implementation

This Android project starts from the user's CodeSpace 3.18.4 source. The complete desktop/web source is retained under `codespace-core-3.18.4/`; the Android app bundles the CodeSpace UI and adds native Kotlin adapters. The current source identity is `3.19.1-android-v51.25`. This is a development source build, not a verified APK release.

## Implemented Android capabilities

- Native Kotlin Android application shell with the CodeSpace UI bundled locally (not a remote website wrapper).
- Android WebView browser with URL entry, back/forward/reload, up to eight tabs, persistent cookies, file chooser, downloads and screenshots.
- Browser bridge from the trusted bundled CodeSpace UI for navigation, CSS click/type, scroll, DOM inspection, screenshots, bounded network/console diagnostics, a DOM/ARIA accessibility outline, CDP inspection of the embedded WebView and approval-gated Local/SAF file uploads. External websites cannot access the native JavaScript interface.
- Local / Render / Auto sandbox selector. Local API calls execute through the native adapter and never fall back to Render. Render uses the configured HTTPS Agent Server URL and bearer token.
- Android SAF folder picker with persisted read/write permission. Local filesystem list/read/write/mkdir/delete/rename/search and directory browsing use the selected tree when mounted, otherwise the app-private workspace. Mutating operations require approval. File operations are bounded and paths are confined.
- Native provider POST streaming and cancellation through `HttpURLConnection`; existing CodeSpace SSE parsing remains in the shared client. HTTPS provider endpoints and HTTP loopback only are permitted.
- Persistent sessions and project memory; bounded app-private configuration get/set. Per-file text history now supports approved undo/redo with up to 10 snapshots per file (400 KB each).
- Project understanding scan and review-only project-memory draft generation.
- Bounded local code index: rebuild/status/staleness/search/symbol lookup/references/related files/project map. This is lexical and heuristic, not a full AST or LSP index.
- Persisted Android Local task records and cancellation for index rebuild/static diagnostics plus approval-gated command, test, build and lint jobs in app-private Local workspace.
- Native JGit support for app-private Local repositories: init/status/diff/stage/unstage/discard/commit/log/branches/checkout and HTTPS remote add/remove/list/fetch/fast-forward-only pull/non-force push. Persisted live SAF workspaces use the separate Termux Git bridge for approved fetch/pull/push over HTTPS or SSH; SSH requires an independently verified host key in Termux `~/.ssh/known_hosts`. The bridge never imports private keys or accepts unknown host keys automatically; already-created linked worktrees are supported by the SAF Termux Git bridge when their standard metadata validates; creating/removing worktrees and app-private Local JGit worktrees remain unsupported.
- Whole-project ZIP checkpoints for app-private and SAF workspaces, with bounded archive contents, SHA-256 comparison, approved restore and automatic safety checkpoint.
- Approved Android interactive PTY terminal with a controlling TTY, xterm.js UI, input/control sequences, resize, incremental output and process-group shutdown. The separate `/run` command endpoint remains non-interactive. LSP servers, MCP stdio servers, background commands and non-PTY shell commands now receive an explicit minimal child environment; inherited proxy, Java/Node injection, loader-preload and unrelated app variables are removed while validated Android linker paths are retained. These processes still run as the app UID, not in an OS-level sandbox.
- Embedded Python 3.13 via Chaquopy and Node.js Mobile 24.22.1 via a pinned Android `libnode.so` archive + JNI bridge. Both run approved project scripts in the app-private Local workspace; neither runs in SAF trees. Python packages can be installed from PyPI using the bounded SHA-256-verified `py3-none-any` wheel/dependency resolver; this is not full pip.
- Native Android Local Node package dock and constrained registry installer: resolves regular/optional dependencies from `registry.npmjs.org`, verifies SHA-512/SHA-1 tarball integrity, writes `package.json` and a v3 lockfile, and supports list/remove. Install/remove require native approval; installs are serialized and bounded to 250 MB workspace use.
- Explicit 501 errors for unimplemented Local routes. No silent Render fallback.
- Cloudflare/CAPTCHA challenges remain visible and user-solvable; no bypass is attempted.

## Known Android Local limitations

This is not full desktop Agent Server parity. Important gaps remain:

- The interactive PTY supports Android `/system/bin/sh` and bundled GNU Bash 5.2.37 for `arm64-v8a` and `x86_64`. The Bash runtime is cross-compiled with Android NDK r27+, packaged as a verified APK asset, installed on first use, and launched through `/system/bin/linker64`. Node.js and Python interactive REPLs are not wired into the PTY; their script/inline execution remains separate. SAF folders cannot be terminal working directories, and terminal sessions are not persistent across app process restarts.
- A full npm CLI is not bundled. The constrained installer is not a replacement for npm: it does not run lifecycle scripts, generate npm `.bin` wrappers, solve peer-dependency conflicts, or support Git/URL/file/workspace/alias specs, native `.node` add-ons, `npm ci`, `npm update`, `npm audit` or `npm publish`. Node `child_process.spawn`/`exec` and `fork` are supported when the standalone Node runner is present in `nativeLibraryDir`; detached children are explicitly blocked and stop/timeout kills the managed process group. This path is source-verified but still requires a real Android build/device test. SAF execution remains unsupported.
- Python runtime package installation (`pip`), SAF execution, interactive stdin and native-extension timeout enforcement are not implemented.
- Native LSP JSON-RPC transport, document sync, diagnostics and editor completion/F12 definition/Alt+F1 hover/Shift+F12 references/Ctrl+Shift+O document symbols/Shift+Alt+F formatting/F2 rename/Ctrl+Shift+Space signature help/Ctrl+. code actions/Alt+F3 document highlights are implemented for external Android-compatible language servers configured in `.codespace-tools/lsp.json`. Direct executable servers and Node-based JavaScript server entrypoints launched through the packaged Android Node runner are supported; no language-server packages are bundled. Rename currently applies only to the active document; cross-file workspace edits and server-command code actions are intentionally not auto-executed. The editor-integrated Node debugger supports Local `.js`, `.cjs` and `.mjs` only; full external DAP interoperability and cross-runtime debugging are not implemented. The lexical index is not a substitute for LSP/AST services.
- Background tasks now support bounded approval-gated shell commands and test/build/lint commands for app-private Local folders. Web-crawl and retry tasks remain unsupported locally.
- Desktop-equivalent VS Code extension hosting, full npm/pip compatibility, bundled language servers, broad sandbox provider lifecycle and full desktop Chrome/Playwright DevTools parity remain incomplete or Render-dependent. Android Local now has a native WebView CDP path plus bounded network/console diagnostics, DOM/ARIA accessibility outline and chunked approved uploads; exact System WebView coverage and on-device/real-site acceptance remain pending.
- SAF cross-folder moves use bounded copy-and-verify fallback where the provider lacks native moves. SAF Git remains partial: the Termux bridge supports approved HTTPS/SSH fetch, clean-tree fast-forward-only pull and explicit non-force branch push on live shared-storage paths. HTTPS credentials must already be stored in Termux `~/.git-credentials` (plaintext in Termux private storage); SSH uses Termux OpenSSH keys and strict pinned-host verification. App-private Local JGit remains HTTPS-only with its separate in-app credential prompt. Existing linked worktrees are supported by the Termux Git bridge when the .git pointer, gitdir backlink and commondir validate; worktree creation/removal/pruning and content://-only SAF providers remain unsupported for Termux Git.
- Python, Node and shell code execute with the Android app UID and available app permissions. LSP and MCP child processes receive a reduced environment, but this does not restrict their filesystem access, network access, process capabilities or access to app-private data. Per-run approval, working-directory checks, a separate Node service process and environment cleanup do not create an OS-level security sandbox. Do not run untrusted project code.
- The first Android Gradle build downloads the pinned ~113 MB Node Android library and resolves Chaquopy/JGit/AndroidX artifacts. The Node archive is hash-verified before packaging.

See `ANDROID-FEATURE-PARITY-3.18.4.md` for the API-level parity ledger and `FINAL-RELEASE-STATUS.md` for verification scope.

## Build prerequisites

- Android Studio or AndroidIDE-Rv2 with Android Gradle Plugin 8.7.3 support.
- JDK 17 (or a compatible newer JDK/Gradle combination).
- Android SDK Platform 35 and Build Tools 35.x.
- Android NDK r27c (`27.2.12479018`) and CMake 3.22.1.
- Gradle 8.9 or a compatible Gradle wrapper generated by Android Studio/AndroidIDE.
- Internet access for first dependency resolution and the SHA-256-verified Node.js Mobile native archive (~113 MB), plus Chaquopy/JGit/AndroidX artifacts.

From the project root:

```bash
gradle :app:assembleDebug
```

The expected debug APK path is `app/build/outputs/apk/debug/app-debug.apk`. Install it from AndroidIDE or with `adb install`. No APK is included in this source ZIP because this build environment did not have the Android SDK or Gradle installed.

## Security and storage notes

- Without a selected folder, the Local workspace lives in app-private `files/workspace`. With SAF selected, the app uses the persisted user-selected tree URI and a `saf://workspace` virtual root; the project is not copied into app-private storage.
- SAF paths reject traversal segments and operations remain inside the granted document tree. File reads/writes have explicit size limits; mutating operations require approval.
- Configuration, sessions, task records, project index and project memory are stored under the app's private storage. Configuration can include provider credentials; do not share an exported configuration file unless you intend to share its contents.
- WebView file access is disabled for arbitrary browser pages. File chooser/download flows use Android's document picker.
- Third-party camera/microphone permissions are denied by default.
- No CAPTCHA, Cloudflare, bot-check or access-control bypass is implemented.

## Verification performed for this source update

- CodeSpace core `npm test`: 127 passed, 0 failed.
- Android feature verifiers: 521/521 source checks across all 25 Android verifier scripts.
- Canonical HTML/CSS parity and deterministic JavaScript bundle rebuild: passed; the generated bundle is syntax-checked after each rebuild.
- Android Node package-manager integration verifier: 24/24 source checks passed.
- Android LSP and Python package manager verifiers: 25/25 and 28/28 source checks passed; Python resolver behavior harness: 9/9. `AndroidNodePackageManager.kt` also passed a `kotlinc` syntax/type smoke-check against minimal JSON/Android stubs; this is not an Android SDK build or live registry/device test.
- Node.js Mobile runner, child-process hook, process-group cleanup and generated-hook verifier: 50/50 passed.
- Android runtime source verifier (Python + Node integration): 22/22 passed.
- Android Local route/static verifier: 24/24 passed.
- Android SAF static verifier: 16/16 passed.
- Host C++ syntax check for `native-pty.cpp` passed using JDK JNI headers. Earlier host syntax checks for `native-node.cpp` and `native-node-runner.cpp` used a stub Node declaration. These checks do not validate Android NDK headers, ABI output, or actual `libnode.so` linking.
- Kotlin parser-only check: no syntax diagnostics. This parser-only check is not an Android compile; Android framework symbols were unresolved because no Android SDK classpath was present.
- ZIP integrity check passed after packaging.

Not performed: Gradle/Android compilation, APK signing, install, physical-device acceptance, live Render API testing, or real-site browser testing. Do not treat static source checks as proof of runtime success.

## Rebuilding the Android browser bundle

The Android WebView bundle is generated from the modular `codespace-core-3.18.4/src-js/` sources. After changing those modules, run from this directory:

```sh
node build-android-web-bundle.cjs
node --check app/src/main/assets/codespace-web/js/app.js
```

The build script preserves the Android-specific Local bridge and composes all numbered browser modules in deterministic order. Run every `verify-android-*.cjs` source verifier and `npm test` under `codespace-core-3.18.4` before packaging. The core `verify:all` script timed out when run as one chained command in this environment; its individual verifier scripts were run separately, and each completed successfully.

### Web Extension Host filesystem API (3.18.4 update)
The sandboxed Web Extension Host now exposes a constrained `vscode.workspace.fs` bridge for `readFile`, `writeFile`, `stat`, `readDirectory`, `createDirectory`, `delete`, and `rename`. Reads are workspace-bounded; mutations use native permission approval; RPC requests time out after 15 seconds. File access is limited to the active workspace and text-compatible files up to the native 1 MB operation limit. This is a partial Web Extension API implementation, not full VS Code API compatibility; Node extension-host endpoints and full editor/document APIs are still incomplete.
