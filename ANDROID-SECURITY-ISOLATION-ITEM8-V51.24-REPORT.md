# CodeSpace Item 8 — Security Isolation Update

**Source version:** `3.19.1-android-v51.24`  
**Android versionCode:** `31894`  
**Baseline:** CodeSpace v51.23 — `CodeSpace-Android-Item7-SAF-Linked-Worktrees-v51.23.zip`  
**Baseline SHA-256:** `b7ab992b9240c1c3158ca7b00c5e9e3c83c9b18b0abedfc094d3b710f432592e`

## Summary

This update adds defense-in-depth environment isolation for Android child processes. It does **not** create an operating-system sandbox and does not change the Android UID or permission model.

The new `AndroidChildProcessEnvironment` helper clears the inherited `ProcessBuilder` environment and reconstructs a minimal environment from explicitly supplied variables. Only validated Android runtime roots and approved library search paths are retained from the parent environment. Inherited proxy variables, Java/Node injection options, loader overrides, and unrelated ambient process variables are not carried forward.

Explicit variables are validated and bounded: at most 64 entries, valid environment key syntax, values limited to 8 KiB, no NUL/newline/carriage-return characters, and a 32 KiB aggregate limit. Reserved Android/runtime and dynamic-loader variables cannot be supplied by callers.

## Android runtime paths updated

- **MCP stdio:** launches with explicit HOME, TMPDIR, PWD, PATH and locale values; the executable remains constrained to the existing `.codespace-tools/bin` policy and is passed directly to `ProcessBuilder` without a shell wrapper.
- **Language servers:** launches with an explicit environment and retains CodeSpace's deliberate bounded Node memory option. `.codespace-home` and `.codespace-tmp` are checked to remain within the selected workspace and are rejected when they are symlinks.
- **Background command/test/build/lint tasks:** use explicit bounded environments rather than inheriting the app process environment.
- **Non-PTY terminal commands:** use the same child environment policy.
- **Interactive PTY:** its native implementation already builds a fresh `execve` environment. The Kotlin terminal environment input path was tightened to reject app-controlled path variables, loader injection, Android runtime variables, Java/Node injection settings, Python startup hooks, shell startup controls, and sensitive Git configuration/SSH command variables.

The helper preserves only expected Android runtime path variables. `LD_LIBRARY_PATH` entries are retained only when normalized and under Android system/APEX/vendor/product/ODM locations or CodeSpace's own app-private/native-library locations; untrusted and other-app library directories are filtered.

## Independent second review

A separate review checked process environment leakage, key/value validation, aggregate bounds, Android linker compatibility, app-vs-other-app library paths, PATH construction, MCP executable resolution, LSP memory configuration, shell startup hooks, Git environment override paths and validation-before-mutation behavior.

The review found and corrected two issues before packaging:

1. LSP home and temporary directories needed explicit symlink rejection as well as canonical workspace-boundary checks.
2. `LD_LIBRARY_PATH` needed to exclude native-library directories belonging to other installed apps, while preserving system directories and CodeSpace's own paths.

An older Phase 26 test allowlist also needed to recognize the existing Item 7 SAF remote-Git UI change in `codespace-core-3.18.4/src-js/20-git-permissions.js`. The test expectation was updated to describe the intentional earlier change; runtime Git permission behavior was not changed in this Item 8 update.

## Verification results

| Verification | Result |
|---|---:|
| All root `verify-*.cjs` scripts | **57/57 passed** |
| `verify-android-process-isolation.cjs` | **12/12 passed** |
| Pure-JVM child environment harness | **19/19 passed** |
| Phase 26 native permission regression suite | **67/67 passed** |
| Real host child-process environment probe | Passed |
| JavaScript syntax / prior bundle integrity checks | Passed as recorded by the source verifier suite |
| ZIP integrity | Verified after packaging |

The Kotlin environment harness compiles the production helper on the host JVM and launches a real `/bin/sh -c env` child to verify that inherited `JAVA_TOOL_OPTIONS`, proxy and secret-like variables are not present in the child's environment. It also checks Android path preservation, foreign app library path filtering, explicit variable preservation, reserved variable rejection and size/input bounds.

A broader combined selection of Node tests was attempted separately but reached its 120-second timeout. It is **not** counted as a passing test suite. The complete root verifier set and the separately executed Phase 26 suite did finish successfully.

## Security boundary and remaining risks

This is environment hygiene and defense-in-depth, not process isolation. All these child processes still execute under the CodeSpace Android app UID and retain the app's granted filesystem and network permissions. This change does not create a separate UID, Android isolated process, SELinux domain, seccomp policy, filesystem namespace, mount namespace or network namespace.

Consequently, an untrusted MCP server, language server, extension, package script or project command can still access resources available to the app process and can communicate over the network. Environment filtering reduces accidental inheritance and selected injection vectors; it does not make arbitrary third-party code safe. Continue to run only trusted tools and review permissions/approvals before execution.

No new runtime dependency was added. Node/Python runtime implementations, browser automation, native execution engines and desktop-only source were not modified as part of this update.

## Validation not performed

- No Android Gradle/Kotlin Android compilation.
- No APK assembly, signing, installation or launch.
- No emulator or physical-device test.
- No Android linker/device validation of retained native library paths.
- No live Android MCP, LSP, terminal or SAF provider integration test.

The results above therefore establish source-level verification and host-JVM policy behavior only. Device-level validation remains necessary before treating this as a tested Android release.
