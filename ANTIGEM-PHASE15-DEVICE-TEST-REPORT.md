# Phase 15 — Device Test Report (actual environment and limits)

Date: 2026-11-25

## 1. Device facts observed

| Check | Command / result |
| --- | --- |
| ABI | `getprop ro.product.cpu.abi` → `arm64-v8a` |
| Android | `getprop ro.build.version.release` → `14`; SDK 34 |
| Model | Infinix X6881 |
| UID | `u0_a2089`, SELinux context `u:r:untrusted_app_27:s0:c41,c264,c512,c768` |
| Installed CodeSpace package | `pm path com.codespace.android` → `/data/app/~~CLJwJiiQ1156UF0ue5pUkA==/com.codespace.android-M03RI5_2Zr261JBiT2Higw==/base.apk` |
| Launch | `am start -n com.codespace.android/.MainActivity` returned no error |
| `adb` | not available inside this sandbox |
| UI input | `/system/bin/input keyevent 4` → `SecurityException: Injecting input events requires … INJECT_EVENTS` |
| UI dump | `/system/bin/uiautomator dump …` → `app_process: inaccessible or not found` |
| Screenshot | `/system/bin/screencap -p` produced a zero-byte file |
| Version query | `pm dump` → `Permission Denial … missing android.permission.DUMP` |

## 2. APK installation attempts (real commands, real failures)

1. `pm install -r /sdcard/Download/CodeSpace-AntiGem-Phase14.apk`
   - Failed: system_server cannot read `u:object_r:fuse:s0` path from this UID.
2. Copied APK to app-private files and retried:
   - Failed: system_server cannot read `u:object_r:app_data_file:s0:c41,c264,c512,c768`.
3. Copied APK to `/sdcard/Android/data/com.tom.rv2ide/files/`:
   - Failed: system_server cannot read `u:object_r:media_rw_data_file:s0:c41,c264,c512,c768`.
4. `pm install-create` without installer package:
   - Failed: `SecurityException` (cross-user / missing package identity).
5. `pm install-create -r -i com.tom.rv2ide --user 0`:
   - Succeeded: session created. `install-write` with a path still failed because system_server reads the path and SELinux denies it.
6. `install-write … -` (stdin reverse mode):
   - Failed: `Reverse mode only supported from shell or system`.
7. Session was abandoned with `pm install-abandon`.

Conclusion: **this sandbox cannot install a replacement APK, inject UI events, dump UI, or capture the screen.** It can only launch the already-installed activity with `am start`, which provides no verifiable UI evidence.

## 3. What Phase 15 actually verifies

- Real pinned bridge binary on this ARM64 device (Phase 14 evidence, rerun in Phase 15 regression): loopback bind, framed auth, relay/SSE route auth, graceful shutdown.
- A new debug-only `/dev/phase15-selftest` endpoint that calls the **actual app-local terminal functions** (`localTerminalStart`, `localTerminalWrite`, `localTerminalRead`, `localTerminalResize`, `localTerminalInfo`, `localTerminalStop`, `localTerminalRun`, `localTerminalSignal`, `terminalEnvEntries`, `phase14ReconcileTerminals`) and reports real results. It is callable through an instrumentation test or the existing native adapter on a device where the APK is installed. It never changes permission mode; privileged steps are explicitly skipped unless the user already selected `all`.
- Source/build regression: all suites pass, APK and GPL archive build successfully.

## 4. Tests still pending on a device with ADB / UI access

All items in `ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md`: app startup UI verification, interactive PTY, ANSI rendering, multi-session, signals/cancellation with process checks, live OpenCode tool calls with a real model, permission dialogs/denials, SSE streaming/reconnect, SAF behavior, bridge restart and app-restart recovery.

These are **pending**, not skipped-as-passed. Phase 15 does not claim full app-level completion.
