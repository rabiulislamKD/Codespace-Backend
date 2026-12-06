# CodeSpace Android 3.18.4 — managed language runtimes

## Python runtime

The Android app now uses **Chaquopy Python 3.13** bundled into the APK. It is started from `MainActivity.onCreate` and exposed through the native Local API:

- `POST /runtime/status`
- `POST /runtime/python/exec` with `{ "source": "print('hello')", "cwd": ".", "args": [], "timeout": 30 }`
- `POST /runtime/python/run` with `{ "path": "scripts/check.py", "args": [], "timeout": 30 }`

Each execution requires a native Android approval. Script files and working directories must remain inside the active workspace; SAF projects are imported into a private app-data mirror before execution. Inline source is limited to 512 KB; output is limited to 60,000 characters; a request is limited to 120 seconds; runs are serialized through one embedded interpreter. A Python line trace enforces a cooperative execution deadline for ordinary Python code. A native extension or blocking system call may not respond to that timer.

**Security boundary:** this is not an OS-level sandbox. Python code runs with the Android app UID and can use the app's available filesystem and network permissions. Do not run untrusted code. SAF-selected document trees are not direct Python working directories; the SAF execution mirror supplies the POSIX working directory. `pip install` is not enabled at runtime; packages must be added to the Chaquopy build configuration and rebuilt.

Chaquopy 17.2.0 is configured for Python 3.13.16 and `arm64-v8a` / `x86_64`. The current compatibility table lists Android Gradle Plugin 7.3 through 9.5 and minSdk 24 or higher; this project uses AGP 8.7.3 and minSdk 26. See the official [version summary](https://chaquo.com/chaquopy/doc/current/versions.html) and [Gradle setup](https://chaquo.com/chaquopy/doc/current/android.html).

## Node.js runtime

The Android app now integrates **Node.js Mobile 24.22.1** using the full Android `libnode.so` build from the `fogtape/nodejs-mobile` maintenance fork. The pinned mobile archive is `v24.22.1-0`; Gradle downloads it on the first build, verifies the archive SHA-256 (`d6fd9f610fe5d81fede8f0d400c5a62723247725a19831835f15abf4f0604250`), rejects unsafe archive paths, limits extraction to 350 MB, and packages only `arm64-v8a` and `x86_64` runtime libraries. The full flavor is selected so Node Inspector is available to the editor debugger and SQLite APIs are available to the local database service.

Native Local endpoints:

- `POST /runtime/node/status`
- `POST /runtime/node/run` with `{ "path": "scripts/check.js", "args": [], "cwd": ".", "timeout": 60 }`
- `POST /runtime/node/exec` with `{ "source": "console.log('hello')", "cwd": ".", "timeout": 60 }`
- existing `/run` and terminal session read/list/stop flows can dispatch and manage Node script sessions; the interactive `/term/start` PTY is currently an Android `/system/bin/sh` terminal, not a Node REPL.

Each Node execution requires native user approval. JavaScript source is limited to 512 KB, script files to 8 MB, and a run to 600 seconds. The Node process runs in a dedicated Android service process so `process.exit()` cannot terminate the CodeSpace UI process. The one-shot native runtime process is terminated after each run; a later run receives a fresh process. Output is capped at 1.5 MB. The native service uses app-private HOME, TMPDIR and portable V8 compile cache paths.

**Compatibility and security boundaries:** Node runs under the same Android app UID and permissions; the extra service process is lifecycle isolation, not an OS-level project sandbox. Execution uses the app-private Local workspace or the app-private SAF mirror. A full npm CLI and Node interactive stdin/PTY integration are not implemented. Non-detached child processes are supported through the managed Node process group; SAF execution uses the app-private mirror. A separate constrained registry installer is available for the app-private Local workspace and SAF execution mirror. The bundled Inspector is exposed through a loopback CDP transport and a DAP-compatible API adapter; an Android Local editor Debug dock now launches `.js`, `.cjs` and `.mjs` files, applies gutter breakpoints and provides stack/variables, evaluation, pause/continue and step controls. This editor path has source checks only and requires device verification. Do not run untrusted project code.

The source archive does not contain the 113 MB native binary. A network connection is required for the first Gradle build to download and verify it. The `v24.22.1-0` mobile artifact is a GitHub prerelease build from the Node Mobile fork, based on Node.js 24.22.1; it is not represented as an official Node.js project Android distribution. See the [mobile runtime source and release notes](https://github.com/fogtape/nodejs-mobile).


## Android Local Node package installer

The editor Debug dock contains a **Packages** view backed by native Kotlin endpoints:

- `POST /runtime/node/packages/status`
- `POST /runtime/node/packages/list`
- `POST /runtime/node/packages/install` with `{ "packages": ["express@^5"] }`
- `POST /runtime/node/packages/remove` with `{ "name": "express" }`

Install/remove operations require a native Android approval. The installer contacts only `https://registry.npmjs.org/`, verifies the published SHA-512 or SHA-1 tarball integrity, disables redirects, rejects archive traversal/links/special files, and applies bounded metadata/download/file/dependency/workspace limits. It resolves regular and optional dependencies, preserves existing lockfile package entries, skips optional prerelease versions unless explicitly requested, and writes a minimal lockfile v3. Concurrent mutations are serialized. It runs against the app-private Android Local workspace or the persistent app-private SAF execution mirror. In SAF mode, `node_modules` remains in the private mirror and is excluded from export to the selected document tree; package manifests/lockfiles follow the existing SAF sync policy.

This is **not the npm CLI**. It does not execute lifecycle/prepare scripts; does not create npm `.bin` command wrappers; does not implement npm's peer-dependency conflict solver; and rejects native `.node` modules, Git URLs, remote URLs, local file/workspace/alias specs and unsupported OS/CPU combinations. npm commands such as `npm ci`, `npm update`, `npm audit` and `npm publish` are not provided. The supported semver resolver covers common tags, exact, wildcard/partial, caret, tilde, comparator and OR ranges, with SemVer 2.0 prerelease identifier ordering. It is still not a complete npm-semver implementation or peer-dependency solver. These source checks have not been followed by a live registry install on Android.

## Build notes

The project needs network access on the first Gradle build to resolve the Chaquopy 17.2.0 plugin/runtime artifacts from Maven Central. No separately installed host Python is required by the app at runtime. The Gradle build must still resolve Chaquopy's plugin and native runtime artifacts from Maven Central. This source package has not been compiled with Android Gradle in the current build environment; final integration must be verified through `gradle :app:assembleDebug` and an on-device smoke test.


## Node debugger adapter and editor update
The Node Inspector CDP bridge now has a DAP-compatible API layer and an editor-integrated Android Local Debug dock. See `ANDROID-NODE-DAP-ADAPTER-3.18.4.md` for launch workflow, controls and boundaries. Full Gradle compilation, device debugging and external DAP-client interoperability remain unverified.


## Shell capability boundary

Android Local always provides `/system/bin/sh`. GNU Bash 5.2.37 is bundled for `arm64-v8a` and `x86_64`, built against Android Bionic with the configured NDK, checksum-verified during build and installation, and launched through `/system/bin/linker64` to comply with app-data execution restrictions. Bash is never silently substituted with `sh`.
