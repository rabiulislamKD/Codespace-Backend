# CodeSpace Android v49 — SAF-aware Termux Git integration

This document records the source changes, architecture, verification and limitations for the SAF-aware Git bridge. The prior v48 retry-fix APK was preserved; no selected Website files were modified, copied, mirrored or auto-initialized by this work.

## Root cause

Two separate legacy problems were fixed:

1. **SAF Git was unavailable.** `localGitRequireWorkspace()` rejected every SAF folder because the app-private JGit implementation cannot operate on `DocumentFile` trees. Git routes therefore rejected the selected live folder and the agent had no audited Git path for SAF workspaces.
2. **Runtime capability reporting conflated capabilities.** `localRuntimeCapabilities()` advertised `termux_shell` using the OpenCode-specific RUN_COMMAND probe, and gated it with `!saf`. That did not mean a generic Termux shell existed: only the audited OpenCode bridge existed. Separately, `/info` and tool metadata hard-coded “Bash 5.2.37” even when the bundled Bash executable was absent from the APK, while `run_command(shell=bash)` correctly failed. `runtime_check` and `run_command` therefore disagreed.

## Architecture

- `TermuxGitPolicy.kt` — pure JVM-testable allowlist, argument validation, path/reference/remote validation and repository-root detection. No Android dependencies.
- `AndroidTermuxGit.kt` — dedicated SAF Git bridge. It reuses `AndroidOpenCodeRuntime.runTermuxCommand()`; it does not add a second Termux bridge. It resolves the persisted SAF tree through `AndroidOpenCodeWorkspace.resolve()`, requires live read/write persisted permission, rejects `saf-mirror`, validates a canonical shared-storage POSIX path before every execution, and runs `/data/data/com.termux/files/usr/bin/git -C <verified live path> ...` with Termux home as the RUN_COMMAND workdir.
- `MainActivity.kt` — keeps JGit for the app-private Local workspace and routes SAF Git through `safGit*` helpers. Read operations are unprompted; writes use the existing `requestLocalApproval()` and its audit path. `/git/*` handlers return parsed UI-compatible JSON plus `runtime: "termux_git"`.

The actual selected folder observed in diagnostics was `/storage/emulated/0/Website` with `mirrored: false` and `permissionOk: true`. It exposes a live POSIX path, so the Termux Git bridge is applicable. No `.git` entry was found in that folder, and no repository was initialized.

## Security

- Executable and arguments are passed separately; no shell string is assembled and no arbitrary shell endpoint is exposed.
- Read allowlist: `status`, `diff`, `log`, `branch`, `show`, `remote`, `rev-parse`.
- Write allowlist: `init`, `add`, `restore`, `commit`, `switch`, `checkout`, `merge`, `reset`, `branch`, `remote`.
- Blocks `git clean`, `git reset --hard`, force-push, fetch/pull/push in SAF, arbitrary `-c`, `--exec-path`, `--upload-pack`, `--git-dir`/`--work-tree` overrides, NUL/newline arguments, absolute paths, `..` traversal, `.git` paths and `:` pathspec magic.
- Refuses linked worktrees, ambiguous ancestor repositories and `.git` files; never follows them into a parent repository.
- Rejects credential-bearing remote URLs and masks userinfo in returned remote URLs.
- Per-workspace `ReentrantLock` provides single-flight protection for write commands; active operations are cancellable.
- Cancellation is honest: it unblocks the caller and reports `CANCELLED`, but Termux RUN_COMMAND has no public process handle, so an already-running Git process may finish. No cancelled result is ever reported as success.

## Capability reporting

The runtime now reports separate rows: `termux_opencode`, `termux_git_saf`, `termux_generic_shell`, `codespace_android_shell`, `codespace_node`, `codespace_python`, and `saf_file_access`. The deprecated `termux_shell` row remains for compatibility but no longer claims OpenCode availability or depends on the absence of SAF. Generic Termux shell is explicitly blocked. Android Bash resolution uses a single `androidShellStatus()`/`androidBashExecutable()` path shared by `/info`, capability rows, the shell inventory and `run_command`; when the verified Bash runtime is absent, the device reports `/system/bin/sh` and states that Bash is unavailable.

## Verification

- Pure JVM `TermuxGitPolicy` harness: 57 pass, 0 fail.
- New source-level `termux-git-saf-v49` suite: 20 pass, 0 fail.
- Relevant Android/SAF/Git/runtime/shell/source verifiers: 167 pass, 0 fail across 8 scripts.
- All modified `src-js` modules and both generated bundles pass `node --check`.
- Generated web bundle and Android asset bundle were rebuilt from source; all Android asset modules now match their canonical `src-js` files, so no stale retry-fix duplicate remains active.
## Device-only tests not performed by the build agent

The following require the installed APK, the Termux `RUN_COMMAND` permission and interactive approval dialogs, so they are reported as not run rather than claimed:

- Live `termux_git_saf` capability probe and `git --version` through RUN_COMMAND.
- Explicit approved `git init` on `/storage/emulated/0/Website`, then read-only status/diff/log/remotes.
- Approved stage/unstage/discard/commit/switch/merge/reset flows against the live folder.
- Approval denial, stale/revoked SAF permission, mirror-only SAF rejection, stale ancestor/linked-worktree rejection.
- Cancellation of a running Git command and confirmation that a cancelled result is never treated as success.

The agent did inspect `/storage/emulated/0/Website` read-only: it exists, resolves to a live POSIX path, has no `.git` entry, and was neither modified nor initialized.

## Build and artifacts

`./gradlew :app:assembleDebug --no-daemon --offline --max-workers=1 --stacktrace` succeeded in 4m 34s (52 tasks: 22 executed, 30 up-to-date). Expected warnings only: experimental local AAPT2 override, deprecated Android APIs, `extractNativeLibs` manifest warning, NDK version mismatch, unstripped native libraries, and skipped bundled Bash runtime with Termux Bash fallback.

- APK: `/storage/emulated/0/Download/Codespace/Codespace-v49.0-SAF-Termux-Git-debug.apk`
- Size: 72,401,968 bytes
- SHA-256: `7bdc1b48037ce814e58f096d8748b8cbc7d1d88487cf989a6a1374c29ba275b4`
- Package `com.codespace.android`, versionCode `31859`, versionName `3.19.1-android-v49.0`
- APK asset verification: `git_operation`, OpenCode `if (typ === 'retry')` and `provider-retry-scheduled` are all present in the bundled `app.js`.
- Source ZIP: `/storage/emulated/0/Download/Codespace/Codespace-v49.0-SAF-Termux-Git-source.zip`
- Source ZIP SHA-256: `52f7a416621e20af92798c68026359bdefb1a311a6ecd4d89822f6016786e25d`
