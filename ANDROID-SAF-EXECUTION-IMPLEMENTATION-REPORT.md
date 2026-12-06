# SAF Process Execution Bridge — Implementation Report

## Implemented

- Added `AndroidSafExecutionWorkspace`, a private POSIX mirror keyed by a stable SHA-256-derived SAF tree identity.
- Revalidates persisted SAF read/write permission before every import.
- Imports files into `filesDir/saf-execution/<workspace-id>/workspace`.
- Uses a SHA-256 manifest to distinguish SAF changes from local mirror changes.
- Preserves local mirror edits when the SAF source remains at the recorded baseline.
- Rejects divergent edits instead of overwriting either side.
- Exports changed files only after confirming the SAF destination still matches the baseline.
- Creates new SAF files only when the path remains absent.
- Verifies writes by reading them back; attempts to restore original bytes if an existing-file write fails.
- Rejects path traversal and symbolic links in the local mirror.
- Does not propagate local deletions to SAF.
- Reapplies executable mode to conventional launchers (`gradlew`, `mvnw`, `configure`, `autogen.sh`, and `.sh`/`.run`/`.command` files).
- Excludes `.git`, `node_modules`, `.gradle`, and `.codespace-python` from export; these remain in the app-private mirror.
- Routes shell commands, interactive PTY, Python, Node, and approved background command/build/test/lint tasks through the mirror.
- Allows the constrained Node and Python package managers to stage packages in the mirror.
- Adds the SAF mirror root to the Node runtime service's working-directory allowlist.
- Updates runtime capability metadata and source-verification checks.

## Safety model and known limits

- Process execution still runs with the CodeSpace Android app UID. This is not an OS-level sandbox; do not run untrusted project code.
- A SAF provider may not support all rename/stream behaviors. Failed reads, writes, verification, or permission checks fail closed and surface an error/conflict.
- Synchronization is per-file compare-before-write, not a provider-wide atomic transaction. A provider that changes files between the final hash check and output stream can still race; this cannot be eliminated generically across SAF providers.
- Local file deletions are not propagated to SAF, to avoid accidental destructive sync.
- `.git`, `node_modules`, `.gradle`, and `.codespace-python` are intentionally not exported.
- SAF Git remote operations, language servers, and APK inspection/extraction remain unsupported. SQLite and MCP stdio use the bounded app-private SAF execution mirror with conflict-checked synchronization.
- Android device testing is required for OEM SAF provider behavior, actual PTY behavior, Gradle toolchain availability, and build output synchronization.

## Verification

Source-level checks:
- `verify-android-saf-workspace.cjs`
- `verify-android-saf-execution.cjs`
- `verify-android-runtimes.cjs`
- `verify-android-shells.cjs`
- `verify-android-pty.cjs`
- `verify-android-terminal.cjs`
- `verify-android-node-runtime.cjs`
- `verify-android-python-packages.cjs`
- `verify-android-node-packages.cjs`
- `verify-android-local-api.cjs`
- `verify-android-local-services.cjs`

All 28 `verify-android*.cjs` source-verification scripts passed, including the new SAF execution suite (22/22 checks). The Android Gradle build and physical device acceptance were not run in this environment because the supplied project archive has no Gradle wrapper and no Android SDK/Gradle installation is available here. Kotlin parser inspection found no syntax diagnostics, but a full Android/Kotlin type-check could not run without the Android and AndroidX classpaths. Source-level verification is not a substitute for an APK build or device test.
