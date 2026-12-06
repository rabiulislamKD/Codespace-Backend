# CodeSpace Android v48 build report

## Source changes

- OpenCode `type: "retry"` events carrying an error object are now treated as retry lifecycle events, not terminal provider errors. The parser continues polling and does not cancel the CLI while OpenCode retries.
- True terminal error events retain the existing structured-error and cancellation behavior.
- Diagnostic redaction is centralized before logcat and shared staging-log writes. It covers the per-run MCP token, Bearer credentials, API/access/refresh-token and authorization assignments, and sensitive CLI arguments. Launch prompts are hidden separately.
- `--standalone` remains intentional only for MCP-enabled chat runs because the per-run MCP endpoint, bearer token, and config overlay must be inherited by that OpenCode invocation. Model discovery remains the shared native Termux `opencode models` command. Tests and v47 documentation now state this split explicitly.
- Android and desktop web bundles were rebuilt from the canonical JS modules.

## Tests

- Focused OpenCode/Termux regression group: 62/62 passed.
- Termux parity checks: 31/31 passed.
- MCP gateway source-integrity checks: 25/25 passed.
- Kotlin diagnostic-redaction function compiled and executed in an isolated Kotlin/JVM harness: 4/4 passed.
- JavaScript syntax checks for source and both generated bundles: passed.

## APK build status: BLOCKED BY BUILD ENVIRONMENT

No APK was produced in this environment. The project has no `gradlew` wrapper, no system `gradle` executable, and no Android SDK `android.jar`/SDK installation. `local.properties` points to a Windows SDK path (`C:\Users\Afrina Akter\AppData\Local\Android\Sdk`) that does not exist in this Linux build container.

The project requests Android SDK Platform 35 and NDK `27.2.12479018`; the Android Gradle Plugin is `8.7.3` (Gradle 8.9 compatible). To build on a machine with Android Studio/SDK installed, update `local.properties` to that machine's SDK path, install the requested SDK/NDK, then run `gradle :app:assembleDebug` from the project root. The debug APK will be under `app/build/outputs/apk/debug/`.

This package is updated source code, not an APK. No build or device-install success is claimed.
