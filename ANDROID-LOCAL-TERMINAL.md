# CodeSpace Android Local terminal

## Interactive PTY

Android Local now supports native interactive terminals. `/term/start` creates a real pseudo-terminal using Android bionic `forkpty()` and starts the validated Android shell with an interactive `-i` argument and a controlling TTY. The default is `/system/bin/sh`; optional Bash is selected only when installed and validated. The existing terminal UI loads pinned xterm.js 5.5.0 and its fit addon from APK assets; the build downloads both npm archives and verifies their SHA-512 integrity before packaging them. Runtime terminal assets do not need a CDN or internet connection.

- `POST /term/start` with `{ "shell": "sh", "cwd": ".", "cols": 80, "rows": 24 }` starts an interactive shell.
- `POST /term/read` with `{ "id": "andterm_...", "since": 0 }` returns `data`, `next`, `baseOffset`, `truncated`, `exited`, and `code`.
- `POST /term/write` with `{ "id": "andterm_...", "data": "..." }` sends keystrokes/control sequences (16 KB maximum per request).
- `POST /term/resize` with `{ "id": "andterm_...", "cols": 100, "rows": 30 }` updates the terminal window size and triggers normal PTY resize behavior.
- `POST /term/close`, `/term/kill`, or `/term/stop` stops the PTY session.
- `POST /term/list` lists recent sessions.

The native PTY supports normal terminal input, Ctrl-C/Ctrl-D, terminal resize, readline and terminal applications that work with the selected Android shell. `/system/bin/sh` is always available. GNU Bash 5.2.37 is built for `arm64-v8a` and `x86_64` during the APK build, bundled as an asset, verified with SHA-256, and installed into app-private runtime storage on first use. Bash is launched through Android’s system linker to comply with Android 10+ app-data execution restrictions. zsh/package managers/external Unix utilities are not bundled, and Node/Python interactive REPLs are not integrated into this PTY yet.

## Command runner and boundaries

`POST /run` remains the separate non-interactive command runner. It uses the validated selected shell with `-c` for a single command and can return captured output. The default is `/system/bin/sh`; an installed optional Bash executable is never silently substituted for it. Commands and PTY sessions run as the Android app UID, never root. They require native approval at startup, are restricted to the app-private Local workspace as their working directory, and SAF folders are not exposed as shell paths. A workspace cwd does not create an OS-level filesystem sandbox: app UID permissions still determine what shell processes can access. The PTY process group is stopped on explicit close and the shell receives a parent-death SIGHUP if the CodeSpace UI process disappears.

At most 8 active terminal processes are allowed. Output is held in bounded memory buffers. Terminal sessions are not persistent across CodeSpace process restarts.

Node.js Mobile 24.22.1 is separately provided by the JNI runtime for approved app-private JavaScript script and `-e` execution (`/runtime/node/run` and `/runtime/node/exec`). Node package installation and Node REPL inside the PTY remain unsupported. The Node runtime now builds a standalone `libcodespace-node-runner.so` alongside `libnode.so` to provide `child_process.spawn`/`exec` and `fork` from approved Local scripts. Detached children are blocked so Stop/timeout can terminate the Node process group. This implementation has host-side hook tests and source checks but still needs Android NDK/Gradle packaging and device acceptance. Python 3.13 is separately provided by Chaquopy (`/runtime/python/run` and `/runtime/python/exec`); Python runtime `pip install` and Python REPL inside the PTY remain unsupported.

## Verification

Run `node verify-android-terminal.cjs` and `node verify-android-pty.cjs` from the project root for static source-contract checks. The PTY C++ bridge can also be syntax-checked with a host C++ compiler and JNI headers. These checks do not replace an Android NDK build or device test. Bash discovery/path validation is statically verified; no Bash binary is included in this source package.


## Android shell availability

- `/system/bin/sh` is the built-in Android shell and is always reported in the Local runtime capability list.
- Bash is not part of stock Android. CodeSpace bundles GNU Bash 5.2.37 for `arm64-v8a` and `x86_64`; the build requires Android NDK r27+ and network access to the official GNU source archive. The build verifies the source archive checksum, and the app verifies the generated runtime SHA-256 before installation.
- The shell path is resolved within the app-private workspace; symlink escapes are rejected. Interactive PTY and one-shot command execution use the same validated executable.
- If Bash is absent, `shell="bash"` returns a direct explanation instead of silently running the command under `/system/bin/sh`. Use `shell="sh"` for POSIX-compatible commands.


## SAF execution mirror (new)

When a SAF tree is selected, terminal and shell commands execute from an app-private POSIX mirror under `filesDir/saf-execution/<workspace-id>/workspace`. Before launch, the app imports the SAF tree using a SHA-256 baseline manifest. After a foreground command, terminal/PTY session, Node session, Python run, or background build/test/lint task completes, changed files are exported only when the SAF version still matches the imported baseline. Divergent edits are reported as sync conflicts and are not overwritten. New files are created only when the destination is still absent. Local deletions are not automatically propagated to SAF.

SAF does not expose portable POSIX mode bits, so known project launchers such as `gradlew`, `mvnw`, and `.sh` scripts regain executable permission in the private mirror. `.git`, `node_modules`, `.gradle`, and `.codespace-python` remain private in the mirror and are not exported by the execution sync. This is a same-app-UID execution environment, not an OS-level sandbox. SAF Git remote operations and language servers remain restricted. SQLite and MCP stdio use the private mirror with conflict-checked synchronization; SAF MCP stdio currently accepts only `.sh`, `.run`, and `.command` launchers.
