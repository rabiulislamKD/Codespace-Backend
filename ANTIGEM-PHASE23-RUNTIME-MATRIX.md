# Phase 23 — Runtime Capability Matrix

Statuses: **PASS** (source check implemented and automated test passes), **PARTIAL**, **BLOCKED**, **NOT TESTED**, **NOT APPLICABLE**.

| Runtime | Detection at runtime | Reported status when healthy | Evidence | Status |
| --- | --- | --- | --- | --- |
| Termux shell | `termuxInstalled`, `termuxPermissionGranted`, live `opencode --version` via Termux `RUN_COMMAND` | `AVAILABLE` | `AndroidOpenCodeRuntime.kt:250/268/447` | **PASS** (detection), live app **NOT TESTED** |
| Node.js Mobile 24.22.1 | build flag + `libcodespace-node-runner.so` executable check | `AVAILABLE` | `MainActivity.kt:5008-5038` | **PASS** (source), runtime **NOT TESTED** |
| Chaquopy Python 3.13 | `pythonReady` from real `Python.start()` in `onCreate` | `AVAILABLE` | `MainActivity.kt:172-182,4992-5007` | **PASS** (source), runtime **NOT TESTED** |
| JGit | `Class.forName("org.eclipse.jgit.api.Git")` | `AVAILABLE` | `MainActivity.kt` capability registry | **PASS** (source) |
| npm registry installer | `AndroidNodePackageManager.status(localRoot)` + node availability | `AVAILABLE` | `AndroidNodePackageManager.kt:54-63` | **PASS** (source), install **NOT TESTED** |
| PyPI installer | Python ready + workspace writable | `AVAILABLE` | `AndroidPythonPackageManager.kt:83-118` | **PASS** (source), install **NOT TESTED** |
| OpenCode CLI v2 | real `--version` probe through Termux login shell; native auth via `opencode auth list` | `AVAILABLE` | `AndroidOpenCodeRuntime.kt:447-479,287-313`; Phase 21 real inference | **PASS** |
| Native PTY / process subsystem | `NativePty.resize(-1,...)` proves JNI library loaded | `AVAILABLE` | `MainActivity.nativePtyAvailable()` | **PASS** (source), in-app PTY **NOT TESTED** |

SAF workspaces report `BLOCKED` for shell, Node, Python, npm, PyPI, Git and PTY by design — file APIs still work. No runtime is reported as execution-ready solely from installed-package metadata.

Live app-level status values require installing the APK and calling `/runtime/capabilities` from the app; this sandbox cannot do that (see device checklist).
