# CodeSpace + OpenCode Performance Pass v37

## Changes

1. `app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt`
   - Cache only successful `opencode --version` probes for 30 seconds using monotonic elapsed time.
   - Termux installation and RUN_COMMAND permission are checked on every probe; failures are never cached.
   - Probe calls are synchronized so simultaneous UI requests cannot launch duplicate version commands.
   - This removes an unnecessary Termux process launch on repeated chat turns without hiding uninstall/permission changes.
2. `codespace-core-3.18.4/src-js/19-activitybar-composer.js`
   - Keep the existing 350 ms polling cadence while OpenCode is producing output.
   - Back off to 500/800/1200 ms after 2/10/30 seconds of silence, reducing idle WebView-to-native bridge calls during provider thinking time.
   - New output resets the silence clock, restoring the responsive cadence.
3. `codespace-core-3.18.4/tests/opencode-performance.test.js`
   - Runtime tests exercise the actual adaptive-delay helper and verify success-only probe caching / live permission checks.

## Expected performance effect (analytical, not device benchmark)

For a 60-second silent provider wait, the adaptive schedule yields approximately 72 polling reads rather than approximately 172 at a fixed 350 ms interval (about 58% fewer idle polls). Streaming output retains the existing 350 ms cadence. Repeated sends within 30 seconds avoid a separate `opencode --version` Termux service invocation.

## Verification limits

Node regression tests and source/bundle checks can validate behavior and wiring. They do not measure Android CPU, battery, memory, real Termux startup latency, or model response latency. APK compilation and physical-device profiling are still required for measured claims.

## Verification observed

- Focused Node performance/bridge/model/index/stream batch — **50/50 passed**.
- OpenCode Termux parity — **31/31 passed**.
- OpenCode MCP config/source integrity — **25/25 passed**.
- OpenCode MCP JavaScript runtime — **6/6 passed**.
- OpenCode auth state — **7/7 passed**.
- OpenCode session routing — **4/4 passed**.
- OpenCode model discovery — **8/8 passed**.
- Real loopback MCP HTTP harness — **12/12 passed**.
- Android terminal — **19/19 passed**.
- Android Git — **25/25 passed**.
- Android SAF execution — **41/41 passed**.
- Workspace search behavior and bounds — **25/25 passed**.
- Browser bridge — **89/89 passed**.
- Android web bundle rebuilt from 32 canonical source modules; canonical OpenCode module and Android module synchronized.
- Total across the listed independent checks: **342 passed**.

## Not run

- Android Gradle/APK build (no Gradle executable or Gradle wrapper in this source package).
- Physical-device CPU, memory, battery, startup-latency or stream-latency profiling.
- Live OpenCode model calls. These changes reduce orchestration overhead, not model-provider inference time.
