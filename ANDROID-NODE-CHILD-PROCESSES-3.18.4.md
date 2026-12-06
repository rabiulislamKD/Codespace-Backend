# Android Local Node child processes — CodeSpace 3.18.4

## Implementation

- CMake builds `codespace_node_runner` from `native-node-runner.cpp`, linked against the same pinned Node Mobile `libnode.so` as the embedded service.
- The runner output is named `libcodespace-node-runner.so` and written to `app/build/generated/node-mobile/jni/<abi>/`, which is already the app's generated `jniLibs` source. `android:extractNativeLibs="true"` and Gradle `jniLibs.useLegacyPackaging = true` request extraction to the app native library directory.
- `NodeRuntimeService` supplies that executable path through `CODESPACE_NODE_EXECUTABLE`. The preloader assigns it to `process.execPath`, allowing Node's standard `child_process.fork()` implementation to launch a new Node instance.
- Node's standard `spawn`, `spawnSync`, `exec`, `execSync`, `execFile`, `execFileSync`, and `fork` APIs are not replaced.
- Node service process group is isolated. Non-detached children inherit the group. Stop/timeout asks the UI process to send SIGTERM, wait 300 ms, then SIGKILL to the group. Detached children are rejected by the preloader to prevent escaping cleanup.
- The exit hook checks the session owner's PID so a forked child cannot mark the parent session complete.

## Boundaries

- Android Local and SAF mirror workspace execution are supported. SAF projects are staged in app-private storage and synchronized with SHA-256 baseline conflict checks.
- Children run with the CodeSpace Android app UID. This is not a container, chroot, seccomp policy or strict OS sandbox. User approval of the parent Node script authorizes its code and child process activity.
- Detached child processes are blocked. At most eight asynchronous children may be active per Node process; children may still spawn additional non-detached children, subject to the same per-process limit, and they inherit the managed process group.
- `fork()` requires the standalone runner to be packaged and executable. `/info` reports `supportsChildProcesses` and `supportsFork` only when this condition is met.
- Node package installation remains a constrained registry installer, not the full npm CLI; package lifecycle scripts and `.bin` generation are not supported.

## Verification status

- Host-side preloader tests verify `fork()` with IPC, `process.execPath` override, detached-child rejection, parent session status ownership and output truncation.
- Static Android source verifier: `verify-android-node-runtime.cjs` — 50/50.
- **Not yet verified:** Android NDK build, APK packaging/extraction, Android dynamic-linker execution, actual Android `spawn`/`fork`, process-group termination on Android, or physical-device behavior. Do not treat this as device-accepted until those tests pass.
