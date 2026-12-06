# CodeSpace Item 8 — Android Security Environment Self-Test

**Source version:** `3.19.1-android-v51.25`  
**Android versionCode:** `31895`  
**Baseline:** CodeSpace v51.24 — `CodeSpace-Android-Item8-Security-Isolation-v51.24.zip`  
**Baseline SHA-256:** `e813ba054ad90a544baaa59f4e6e3aa8597ab41090abb1aeb04993fadbf72636`

## Summary

This update adds a debug-only, on-device verification tool for the Item 8 child-process environment policy. It does not claim to add a new sandbox or change the Android UID/permission model.

The new `android_security_selftest` tool calls the native `/dev/security-selftest` endpoint. The endpoint requires `BuildConfig.DEBUG`, uses the production `AndroidChildProcessEnvironment.configure()` helper, then launches only Android's `/system/bin/env` utility through a `ProcessBuilder` configured by that helper.

The temporary `ProcessBuilder` is seeded with harmless fake values for Java/Node injection settings, proxy settings, a test-only secret variable, and dynamic-loader overrides. No test payload files are created or executed. The process is bounded to three seconds and captured output is capped at 32 KiB. The self-test reports named pass/fail checks only; it does not return environment values, secret values, or full filesystem paths. It does not modify the workspace, preferences, permissions, Installed Tools inventory, or user files.

## What is covered on-device

- The production helper removes inherited Java/Node injection, proxy, secret-like and loader override variables from a child environment.
- Explicit per-process environment values remain present.
- Android runtime roots are preserved only when they match the helper's allowlist.
- `LD_LIBRARY_PATH` retains only normalized Android system/system_ext/APEX/vendor/product/ODM paths and CodeSpace-owned library paths.
- A real `/system/bin/env` child starts and exits successfully with the expected marker and without poisoned variable names.
- Child output remains within the 32 KiB cap and the process wait is bounded.
- A caller-supplied `LD_PRELOAD` entry is rejected before the target `ProcessBuilder` environment is mutated.

The tool is available only on CodeSpace Android Local **debug builds**. In a debug build, ask the CodeSpace agent to run `android_security_selftest`. A successful response reports the number of passed checks and Android SDK level. No workspace needs to be selected.

## Boundaries

This test exercises the production `ProcessBuilder` environment helper inside the real Android app process. It does not launch or validate a live MCP server or LSP server. Existing source verifiers continue to check that MCP stdio, LSP, background command tasks and non-PTY shell command paths call the same helper; those integrations still need separate device smoke tests.

This is not an OS-level sandbox. Child processes still run under the CodeSpace app UID and retain app-granted filesystem and network permissions. It does not create a separate UID, SELinux domain, seccomp policy, filesystem namespace or network namespace. Arbitrary third-party tools and project scripts must still be treated as trusted code only.

## Independent second review

The second review checked:

1. The endpoint refuses release builds before starting any process.
2. The only spawned executable is `/system/bin/env`; no workspace script, package, MCP server, LSP server, shell command or network request is executed.
3. Fake loader paths are unique cache-directory paths and are never created; the helper must remove them before the child starts.
4. The child process has a strict wait bound, drains output while retaining at most 32 KiB, and reports a failure if the reader does not terminate.
5. The response contains check names/status, SDK level and an explicit limitation note, but not child environment values or secret markers.
6. The invalid caller-supplied loader override test compares the entire environment snapshot before/after rejection.
7. The endpoint is routed only through the Android local developer endpoint, and the tool handler refuses non-Android contexts.
8. The new runtime tool introduces no runtime package dependency and no change to existing execution engines.

## Verification results

| Verification | Result |
|---|---:|
| All root `verify-*.cjs` scripts | **58/58 passed** |
| New Android security device-selftest verifier | **12/12 passed** |
| Kotlin child-environment production helper host harness | **19/19 passed** |
| Phase 26 native-permission regression suite | **67/67 passed** |
| JavaScript syntax checks (source modules and generated bundles) | Passed |
| Desktop/Android generated app bundle parity | SHA-256 identical |
| ZIP integrity | Verified after packaging |

The Kotlin 19/19 harness is host-JVM validation of the shared production helper. It is not an Android app compilation or an on-device run of the new endpoint.

## Validation not performed

- No Gradle executable, Gradle wrapper, Android SDK, NDK environment or ADB was available in this build environment.
- No Android Gradle/Kotlin app compilation.
- No debug APK assembly, signing, installation or launch.
- No emulator or physical-device invocation of `android_security_selftest`.
- No live MCP stdio or LSP process integration test on Android.

Therefore v51.25 is a source update with host-side regressions passing; it is not a tested APK release. On the Infinix X6881 / Android 14 device, build and install a debug APK from this source and run `android_security_selftest` to obtain real device evidence. The self-test is intentionally absent from release-build execution.
