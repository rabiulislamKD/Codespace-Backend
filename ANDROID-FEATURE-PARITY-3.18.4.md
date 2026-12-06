# CodeSpace Android — feature preservation and parity ledger

Baseline: **CodeSpace 3.18.4** (`codespace-core-3.18.4/`). This ledger is deliberately explicit: copying the full UI is not the same as porting every backend capability.

## Preservation guarantee

The Android project preserves the CodeSpace 3.18.4 HTML shell and modular frontend sources. The Android-bundled `js/app.js` includes native bridge/streaming adaptations, Android-specific Git remote controls, and Android Local language-service editor integrations; the desktop/core bundle remains separately generated from `src-js/*.js`. The full Agent Server source is retained for Render mode.

**Important:** this is source/UI preservation, not a claim that every feature already executes in Android Local mode.

## Feature groups carried forward from 3.18.4

| Existing CodeSpace feature group | Android status today | Notes |
|---|---|---|
| Main CodeSpace UI, chat, composer, markdown/diff rendering | Bundled | Original 3.18.4 HTML shell and feature modules are retained; the Android bundle includes the Android bridge, Git, LSP and native tool integrations. |
| Provider cards, model catalog, free/paid grouping, reasoning/thinking settings | UI preserved; runtime depends on provider configuration | Provider calls need Android compatibility/network testing. |
| Multi-agent orchestration, context compression, live activity, approvals | UI and JS preserved; backend dependent | Render mode can use existing Agent Server routes; Local adapter parity remains incomplete. |
| Sessions, project memory and app configuration | Partial Local | Native sessions CRUD, app-private project memory and bounded configuration get/set are implemented; app/device lifecycle verification remains pending. |
| Workspace explorer, editor, file operations, checkpoints | Partial native Local | App-private file operations, Android SAF folder selection and bounded DocumentFile operations are implemented; cross-folder SAF moves use bounded copy, SHA-256 verification and conservative source cleanup; SAF Git is partially implemented through the audited Termux bridge for persisted live SAF folders. |
| Integrated browser, tabs, cookies, navigation, upload/download, screenshot | Native Android implementation | WebView tabs and the native browser bridge support navigation, inspection, interaction, screenshots, downloads and approval-gated file-input uploads from app-private Local or SAF workspaces. Uploads are chunked and size-bounded. |
| Browser automation/inspection/console diagnostics | Native Android implementation with documented parity limits | Android Local provides bounded network and console diagnostics, a DOM/ARIA accessibility outline, and an in-app WebView CDP transport for supported System WebView domains. CDP is tab-scoped and requires approval to enable; request/response bodies and WebSocket frame payloads are opt-in and bounded. This is not full desktop Chrome/Playwright or universal CDP parity; device and real-site acceptance remain pending. |
| Terminal, PTY, shell, Node/Python runtimes and packages | Partial native Local + SAF mirror | Approved `/system/bin/sh` and optional Bash, interactive PTY, one-shot shell commands, Node.js Mobile and Chaquopy Python can execute in an app-private SAF mirror. SAF import/export uses SHA-256 baselines and refuses divergent overwrites. Gradle/build commands run through the shell when the required Android toolchain is installed. SAF language servers and OS-level process isolation remain unsupported; SAF SQLite uses a bounded app-private mirror and SAF MCP stdio supports approved shell launchers with conflict-checked synchronization; SAF Git is provided through a separate audited Termux bridge with a narrower command allowlist. Chaquopy Python 3.13 with a constrained pure-Python wheel installer and Node.js Mobile 24.22.1 JNI execution are also available. A constrained, approval-gated npm-registry package installer resolves regular/optional dependencies, verifies tarball integrity and supports list/remove. The Node runtime now builds a standalone runner for standard `child_process` spawn/exec and fork; detached children are blocked and managed process-group cleanup is wired. Shell, Python and Node run as the Android app UID, not an OS sandbox. Python and Node REPLs are not attached to the PTY; SAF code execution uses the app-private mirror with conflict-checked synchronization. Node child runner packaging and process-group behavior still require Android device verification. |
| Git, diff/history/branches/remotes | Partial native Local + SAF Termux bridge | JGit supports app-private Local status/diff/stage/unstage/discard/commit/log/branches/init/checkout and HTTPS remote add/remove/list/fetch/fast-forward-only pull/non-force push. SAF Git uses the audited Termux bridge against the live persisted folder for approved allowlisted reads/writes; SAF fetch/pull/push, linked worktrees, SSH and other advanced operations remain unsupported. |
| OpenCode, skills, connectors, MCP/tool manager | Partial native Local + SAF mirror | Local skills list/read/install/remove and MCP Streamable HTTP + stdio client transports are implemented with approval gates. SAF stdio uses the private execution mirror, allows only shell launchers, and synchronizes additions/edits after tool calls and process exit; deletions remain conservative and are not propagated automatically. OpenCode CLI, broad connector lifecycle and full extension host remain incomplete. |
| VS Code Marketplace and Node extension host | UI/source preserved; Local runtime partial | Node.js Mobile 24.22.1 executes scripts, supports the constrained registry-only package installer and now includes a standalone runner implementation for child_process spawn/exec/fork. The full npm CLI and VS Code extension host are not implemented. The runner is source-verified but not yet Android-build/device verified. Full extension parity is not claimed. |
| Debug adapters, LSP/language servers, webviews | Partial native LSP + Node CDP | LSP process/client features include a per-session server-message pump for common workspace/configuration requests and pushed diagnostics; the editor includes an approval-gated baseline setup for JavaScript/TypeScript, Python, HTML, CSS/SCSS and JSON via npm-installed JS servers. No servers are bundled; semantic tokens and live Android launch/interoperability remain unverified. Node Inspector has a DAP-compatible adapter and an Android Local editor Debug dock for Node scripts; full standalone DAP and cross-runtime debugging remain unsupported. |
| Task Center, sandbox manager, permissions, audit, recovery/self-repair | Partial native Local / Render-dependent | Local tasks include index rebuild, static diagnostics, approval-gated command/test/build/lint, web crawl, cancellation and bounded retry. A strict OS-level sandbox and full sandbox-provider lifecycle remain incomplete. |
| Database tools, HTTP inspect, project indexing/understanding | Partial native Local / Render-dependent | App-private SQLite list/open/schema/query and approval-gated writes are implemented; project understanding and bounded lexical indexing are present. Full database connector and advanced HTTP inspection parity remain incomplete. |
| Desktop Electron menu, Windows portable EXE, Windows-native tool install | Not applicable to Android | These need Android-native equivalents, not literal ports. |

## API parity measurement

The current v51.3 source contains **214 explicit literal route-dispatch labels** in `MainActivity.kt`. This is a source inventory only: labels include internal endpoints and aliases, and do not imply 214 complete features or one-to-one parity with frontend calls. The frontend modules also contain bridge endpoint literals and helper-generated routes, so a raw literal count is not a reliable parity percentage. The explicit local dispatch continues to return a structured unsupported response for unimplemented Android Local operations rather than silently falling back to Render.

The index is a bounded lexical/source index (up to 1,200 supported files, 180 KB per file, 5,000 lines per file); it extracts simple declarations and relative imports, performs text search, and marks the index stale when its workspace fingerprint changes. It is not a language-server AST or semantic compiler index. Android Local tasks persist status/cancellation for index rebuild, static diagnostics, approved command/test/build/lint jobs and bounded web crawls. Failed/cancelled/interrupted command and crawl tasks can be retried with saved parameters, up to three attempts.

All other Local calls must fail explicitly as unsupported; they must never silently execute against Render. In Render mode, the app points at the configured HTTPS Agent Server and can use the server's existing API surface, subject to CORS/auth/network compatibility and live verification.

## Acceptance rule for full feature parity

A feature is marked complete only after:
1. Its existing 3.18.4 UI/control is present.
2. Android Local and/or Render has a real implementation for its required API/runtime.
3. Permission, path, resource, and lifecycle boundaries are checked.
4. A feature-specific test passes, followed by an Android device test.

## Next implementation sequence

1. Build the Android app with the pinned NDK/SDK and verify the standalone Node runner is packaged, extracted and executes real `spawn`/`fork` processes; verify group termination on the target Android device.
2. Add semantic-token support and richer diagnostic/editor decorations to the LSP client; validate the baseline package installer, Android Node runner and live language-server interoperability on-device.
3. Add a Python package workflow; expand the constrained Node package resolver only after runtime/device tests.
4. Complete browser-agent network/console/accessibility/file automation and real-site WebView acceptance tests.
5. Complete SAF Git remote operations only if the policy is safely expanded, improve OpenCode and VS Code extension-host compatibility, then complete the route-by-route Android device acceptance matrix.

**Release rule:** no release notes or UI should claim “all features supported” until the acceptance rule above is satisfied for every retained feature.

## Android SAF workspace folder
- Added Android `ACTION_OPEN_DOCUMENT_TREE` folder selection from the native CodeSpace toolbar.
- Persists the selected folder's read/write URI permission across app restarts.
- When selected, the Local workspace routes filesystem list/read/write/mkdir/delete/rename/search and directory browsing through AndroidX `DocumentFile` and `ContentResolver`; otherwise the original app-private workspace remains the default.
- Uses a virtual `saf://workspace` root and rejects traversal segments. Mutating actions require explicit Android approval. File reads/writes are limited to 1 MB per operation; directory listing/search have bounded results.
- SAF provider rename is supported only within the same parent folder; cross-folder move is explicitly rejected rather than silently copying/deleting.
- Project memory remains app-private; SAF project-memory placement, broader SAF Git remote-operation parity, and general-purpose process isolation are not implemented. SAF Git status/diff/log/show/branch/remote inventory and approved allowlisted writes are routed through the audited Termux bridge; see `ANDROID-SAF-TERMUX-GIT-V49.md`. Python, Node, shell/PTY and background build/test/lint commands use the app-private SAF execution mirror. Language servers remain limited to the app-private Local workspace; SQLite and MCP stdio use the app-private SAF execution mirror with conflict-checked synchronization; SAF Git uses the live-folder Termux bridge rather than the app-private mirror.
- Requires AndroidX DocumentFile 1.0.1 dependency resolution. Android build/device testing remains outstanding until SDK/Gradle are available.

## Consolidated 3.18.4 source handoff
The latest `CodeSpace-3.18.4-Extension-Cards-Fix` modular marketplace source and extra stylesheet are retained in the canonical core tree. The Android-bundled application JS is intentionally not overwritten with the desktop archive's JS because that would remove Android Local bridge and native streaming adaptations. See `FINAL-RELEASE-STATUS.md` for the exact verification scope and remaining Android Local gaps.


## Android Local expansion — configuration, project analysis, index and tasks
- `/config/get` and `/config/set` persist the existing CodeSpace app configuration as JSON under app-private storage, with a 1 MB bound and atomic replacement. This does not sync configuration to Render automatically.
- `/project/understand` inventories up to 1,800 workspace entries, excludes common dependency/build/secret locations, inspects selected small manifests, and returns project type/framework, language counts, entry candidates, scripts and suggestions. It does not execute suggested commands or include source contents in the report.
- `/project/understand/draft-memory` creates reviewable proposed memory entries; it does not save them automatically.
- `/index/*` now supports bounded rebuild, status/staleness, lexical search, declaration lookup, text-based references, related-file/import information and a project map. Import resolution is heuristic and references may match comments/strings; this is not LSP/AST parity.
- `/task/list`, `/task/create`, `/task/retry`, `/task/cancel` provide persisted local task records and one concurrent background task. `index_rebuild`, static `diagnostics`, approval-gated `command`, `tests`, `build` and `lint`, and bounded `web_crawl` tasks are supported. Process tasks run only in the app-private workspace with bounded output and 1–600 second timeouts. Failed/cancelled/interrupted command/crawl jobs can be retried with saved options, up to three attempts.
- The app version label is `3.18.4-android`; no further numbered preview releases are being created. This remains a development source build until Gradle/SDK and physical-device acceptance are completed.

- File history now captures bounded text-file snapshots before Local writes and file deletions. `/fs/history`, `/fs/undo`, and `/fs/redo` retain up to 10 snapshots per file (400 KB per snapshot) in app-private storage and require a visible approval before restoration. This is per-file history, not a Git checkpoint or whole-project snapshot.


## Android Local Git adapter — JGit
- Added JGit 6.10 to the Android app and wired `/git/status`, `/git/diff`, `/git/stage`, `/git/unstage`, `/git/discard`, `/git/commit`, `/git/log`, `/git/branches`, `/git/init`, and `/git/checkout`.
- Git is restricted to a standard `.git` directory in the app-private Local workspace. HTTPS remotes support add/remove/list, fetch, fast-forward-only pull and non-force push with one-time credential prompts; SAF folder trees, linked worktrees, SSH remotes, credential storage, force-push and submodule operations are unsupported.
- Stage, unstage, discard, commit, init and branch checkout request native user approval. Paths are workspace-relative, reject traversal and direct `.git` access; discard is separately approval-gated.
- Commit author defaults to `CodeSpace Android <codespace@localhost>` unless the app's private Git identity preferences are configured.
- Untracked text-file diffs are generated with a bounded 1 MB input limit; normal tracked/staged diffs use JGit's DiffFormatter.
- Static source verification: `node verify-android-git.cjs` — 12/12 passed. JGit dependency resolution, Android compilation and live Git operations are not verified until a Gradle Android build/device test is run.


## Android Local whole-project checkpoints
- Implemented `/checkpoints/list`, `/checkpoints/create`, `/checkpoints/compare`, `/checkpoints/restore`, and `/checkpoints/delete` in the Android Local adapter. Checkpoints are ZIP snapshots stored in app-private storage and work with both the app-private workspace and SAF-selected workspace.
- Snapshot limits: 5,000 files, 8 MB per file, 100 MB total content; checkpoint history is trimmed to at most 20 recent snapshots / approximately 500 MB. Common generated/dependency folders and secret-like files are excluded. Partial snapshots report skipped counts and cannot be used to delete later-added files.
- Compare uses SHA-256 content hashes. Restore requires native approval and automatically creates a safety checkpoint first; later-added files are kept unless the user explicitly opts to remove them, and removal is disabled for incomplete comparisons.
- ZIP entry names are checked against traversal, duplicate entries are rejected, and decompression is bounded per file and total. SAF restore creates missing parent directories.
- Static source verification: `node verify-android-checkpoints.cjs` — 16/16 passed. Live archive restore and SAF-provider compatibility still require Android device testing.


## Android Local native command runner
- Added `/run`, `/term/read`, `/term/stop`, and `/term/list` to the Android Local API so the existing `run_command` and `terminal_read` tool flow can use a native Android process rather than always returning an unsupported-endpoint error.
- Commands are started with `/system/bin/sh -c` as the CodeSpace app UID (never root) and require native Android approval. For SAF workspaces, commands use the app-private execution mirror and compare-before-write synchronization; this is not an OS-level sandbox.
- Foreground jobs have a bounded 1–600 second timeout. Background jobs support output polling and stop; no more than 8 active terminal processes are allowed. Logs are bounded in memory and incremental reads report truncation/offsets. Child processes are stopped when the app activity is destroyed.
- **Security and parity boundary:** this is not a PTY, terminal emulator, container, or strict filesystem sandbox. The process runs under Android's app UID and therefore inherits the app's Android permissions; limiting the initial working directory does not prevent a command from accessing other paths permitted to the app. Native approval is required for each command. Node.js Mobile 24.22.1 and Python 3.13 are available through their separate native runtime adapters for app-private Local code execution, with the approval and security limits documented below.
- Static source verification: `node verify-android-terminal.cjs` — 18/18 passed. The Android shell process itself has not yet been exercised on a physical device; Gradle/SDK compilation and device tests remain required.


## Android Local managed Python runtime
- Bundled Chaquopy 17.2.0 with Python 3.13 and Android ABI filters for `arm64-v8a` and `x86_64`. Python is initialized from the Android activity before the CodeSpace UI loads.
- `/runtime/status` reports the runtime capabilities; `/runtime/python/exec` runs bounded inline Python source; `/runtime/python/run` runs a `.py` script in the app-private Local workspace or the SAF execution mirror. Each request requires native approval, runs serially through one interpreter, accepts at most 512 KB source and 64 arguments, caps output at 60,000 characters, and has a 1–120 second cooperative line-trace deadline.
- Python runs with the Android app UID and its available app permissions; it is not an OS-level security sandbox. Blocking native extensions/system calls may not honour the cooperative deadline. Runtime `pip install` and interactive stdin are unsupported. SAF projects execute from an app-private mirror; pure-Python wheel installs are staged there and synchronized with conflict checks. Python is a separate runtime and is not attached to the interactive PTY.
- Node.js Mobile 24.22.1 is included through a build-time fetched and SHA-256-verified Android native library and JNI bridge. A full npm CLI and interactive Node stdin remain unsupported; the separate constrained public-registry package installer is now available.
- Verification: `node verify-android-runtimes.cjs` — 22/22 source checks; host Python runner tests — 6/6 passed. Chaquopy dependency resolution, Android Gradle compilation and on-device Python execution remain unverified in this environment.


## Node.js Mobile runtime integration (current source update)

- Pinned Node.js Mobile full Android artifact `24.22.1-0` from the `fogtape/nodejs-mobile` maintenance fork, with a Gradle build-time SHA-256 verification step.
- `arm64-v8a` and `x86_64` native libraries and the Node public headers are prepared under `build/generated/node-mobile`; CMake links an app-owned JNI bridge to `libnode.so`.
- A dedicated `:node_runtime` foreground service loads `libnode` and `codespace_node` in its own process, configures app-private HOME/TMPDIR/V8 cache paths, calls `node::Start`, captures output, records exit status, and exits its process after each run.
- `/runtime/node/status`, `/runtime/node/run`, `/runtime/node/exec`, `/run`, and `/term/*` route Node sessions to the native runner with explicit approval and bounded input/output/time.
- Node Inspector is exposed through an approval-gated loopback WebSocket/CDP transport and a DAP-compatible adapter. The editor Debug dock now launches Node scripts and exposes gutter breakpoints, stack/variables, evaluation, pause/continue and stepping. Full npm CLI commands and interactive Node stdin remain unsupported; the constrained registry installer is documented in the latest package-management section.
- Validation at the previous runtime checkpoint: `verify-android-node-runtime.cjs` 39/39; the latest child-process runner update passes 50/50 source and host-hook checks. Android Gradle/Kotlin/C++/device acceptance remains outstanding; the 113 MB binary is downloaded only during a networked Gradle build.


## Consolidated Android Local services added to the current source

- **Skills:** `/skills/list`, `/skills/get`, `/skills/install`, `/skills/remove`. User skills are stored in app-private storage; project skills are stored under `.agent/skills`. Install supports pasted Markdown, raw HTTPS text, GitHub raw/blob sources and repository ZIPs (main/master only), with explicit approval, path-traversal checks, 100 MB compressed / 200 MB expanded archive limits, and bounded file/entry counts.
- **MCP:** `/mcp/list`, `/mcp/connect`, `/mcp/connect-stdio`, `/mcp/tools/list`, `/mcp/tools/call`, `/mcp/disconnect`. HTTP transport negotiates supported protocol versions and holds bearer credentials in memory only. Stdio launches an exact executable from `.codespace-tools/bin` without invoking a shell. Both connection/launch and tool calls require native approval. Local stdio processes run with the app UID, not an OS sandbox.
- **SQLite:** `/database/list`, `/database/open`, `/database/close`, `/database/query`, `/database/schema`. Databases are app-private under `.codespace-data`, capped at 128 MB, and query output at 1,000 rows. Only one SQL statement is accepted; writes and database creation require approval. SAF workspaces cannot use this service.
- **Web crawling:** `/web/crawl` and background `web_crawl` tasks accept public HTTPS URLs, up to 20 pages / depth 2, same-host by default. The crawler checks robots.txt allow/disallow and crawl-delay, filters private/reserved IP ranges before each request, limits page/overall content, and supports cancellation. It sends no browser cookies or credentials. DNS is checked before URLConnection opens the request but the resolved address is not pinned to the socket, so this is a defensive filter rather than a hardened SSRF boundary against DNS rebinding.
- **Task retry:** `/task/retry` retries stored command/test/build/lint or crawl tasks, including interrupted tasks, at most three attempts. A web-crawl retry retains the URL and crawl options.
- **Node Inspector:** `/runtime/node/debug/*` launches a paused Node process and exposes bounded CDP requests/events. The DAP-compatible adapter and editor Debug dock wire launch, breakpoints, stack/variables, evaluation and controls.
- Core verifiers: `verify-android-local-services.cjs` 24/24, `verify-android-node-inspector.cjs` 13/13 and `verify-android-local-api.cjs` 27/27 pass as static/source checks. Actual Android runtime acceptance remains outstanding.


## Android Local Node debugger — editor integration
- `AndroidNodeDapAdapter` maps the Node Inspector transport to stackTrace, scopes, variables, evaluate, URL breakpoints, continue/step/pause, loadedSources and exception/output events.
- Added the `Run and Debug` dock to the editor. Launch waits for a real Inspector target, installs source breakpoints before `configurationDone`, and polls translated events. The dock renders stack frames, scopes/variables and output, and exposes evaluation, pause/continue/step over/in/out and stop. Gutter line-number buttons toggle active-file breakpoints; the Debug menu and standard keyboard shortcuts are wired.
- Launch, attach, breakpoint changes, controls and evaluation use native approval prompts. Scope is Android Local app-private Node `.js`, `.cjs` and `.mjs` scripts only. Worker threads, restart/terminate, setVariable, source maps and standalone VS Code DAP-server interoperability remain unsupported.
- Static verifiers: DAP 25/25 and editor integration 16/16. This is not a substitute for Android Gradle compilation or a real device debugging test; see `ANDROID-NODE-DAP-ADAPTER-3.18.4.md`.


## Android Local Node package management — latest update
- Added native `AndroidNodePackageManager` with `status`, `list`, `install` and `remove` endpoints and a Packages panel in the editor Debug dock. All installs/removals require native user approval; SAF projects use the private execution mirror and conflict-checked synchronization.
- The installer fetches metadata and tarballs only from the public npm registry over HTTPS, verifies SHA-512/SHA-1 integrity before extraction, rejects redirects, archive traversal, links and special files, and limits metadata, compressed/unpacked data, file count, dependency depth/count and total workspace use. Installs are serialized and duplicate direct specs are rejected. Existing lockfile package entries are retained when possible.
- The installer recursively resolves required and optional dependencies, and supports common tags, exact/wildcard/partial, caret, tilde, comparator and OR ranges. It does not execute lifecycle scripts, create `.bin` wrappers, solve peer-dependency conflicts, accept Git/URL/file/workspace/alias specs, install native `.node` add-ons or provide the full npm command surface. This is a constrained package installer, not the npm CLI.
- Static verifier: `verify-android-node-packages.cjs` — **24/24**. Kotlin syntax/type smoke-check against minimal stubs passed. No live registry installation, Android Gradle compilation, APK build or device test was performed.
- The browser bundle now contains 27 modular source files (26 numbered app modules plus PWA module); the source preservation test was updated accordingly.

## Latest Android Local update — Python package management
- Added `AndroidPythonPackageManager` and editor **Python Packages** dock with list/install/remove controls and native API routes `/runtime/python/packages/list`, `/install`, and `/remove`.
- Installs use the app-private Local workspace or SAF execution mirror and require Android native approval. The installer accepts package names or exact `name==version` specs, retrieves package metadata from `pypi.org`, and downloads only `py3-none-any` universal wheels directly from `files.pythonhosted.org` over HTTPS.
- Wheel SHA-256 is checked against PyPI metadata before extraction. Archive path traversal, `.data` install schemes, oversized wheels/files, excessive file counts and total package storage are rejected. Package activation preserves the previous version if replacement fails.
- Installed package directories are added to the embedded Python interpreter's `sys.path` for each execution. Required dependencies are displayed from wheel `METADATA`; users must install them separately. This is **not pip** and does not support version ranges, dependency resolution, source distributions, platform/native wheels, compiled extensions, scripts or build hooks.
- Runtime capability reporting keeps `supportsPipInstall=false` and exposes `supportsPurePythonWheelInstall=true` to avoid claiming pip compatibility.
- Verification: `verify-android-python-packages.cjs` — **21/21**; Kotlin package-manager syntax/type smoke-check against minimal JSON stubs passed; Python helper compiles; Android web bundle builds from **28** modular sources; core JavaScript suite **125/125** passed.
- Not verified: live PyPI installation on Android, Chaquopy import of an installed wheel, Android Gradle/NDK build, APK assembly or physical-device acceptance.

## Web extension host workspace filesystem bridge update
- Expanded the sandboxed Web Extension Host `vscode.workspace` shim with a bounded `workspace.fs` bridge for read/write/stat/readDirectory/createDirectory/delete/rename.
- Worker requests are correlated with request IDs and 15-second timeouts. The main thread maps file URIs into the active workspace and rejects traversal/control-character paths.
- Mutating operations use the existing permission approval flow (`/fs/write`, `/fs/mkdir`, `/fs/delete`, `/fs/rename`). Binary writes that are not valid UTF-8 are rejected rather than silently corrupted. Overwrite rename is not supported.
- This improves compatible Web Extensions that use the filesystem API. It does not implement the full VS Code extension API, text-document/editor events, extension contributions, or Node extension host routes. It is not full VS Code extension compatibility. The Android filesystem API limits file reads/writes to 1 MB per operation and SAF providers may have additional restrictions.
- Verification: `verify-android-extension-host.cjs` 12/12; Android web bundle rebuilt from 28 modular sources; JS syntax checks passed. Android device execution remains unverified.


## v51.3 audit correction
The older parity rows above predate the v49 SAF-aware Git bridge. In v51.3, persisted live SAF folders can use the audited Termux Git bridge for allowlisted repository operations. This is not full Git parity: SAF fetch/pull/push, linked worktrees, SSH remotes and destructive/unreviewed Git options remain blocked. The source contains 214 explicit path-dispatch labels in the Android `MainActivity` dispatcher; this count includes aliases/internal endpoints and is not a direct feature-parity score.
