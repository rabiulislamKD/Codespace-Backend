# Phase 24 — App Execution Path Audit

## 1. Device baseline

- Device: Infinix X6881, Android 14, `arm64-v8a` (`getprop`).
- Installed package: `com.codespace.android` (`pm path`); packaged identity from Phase 23 APK: `versionCode 31857`, `versionName 3.19.1-android-v47.7`.
- Upstream pin `3cd7110…` and bridge SHA-256 `1729db4a…9014` unchanged.

## 2. Send → response trace (source)

`send()` (`19:663-757`) → `runOpenCodeChat()` (`19:521-660`) → native route choice `19:524-530` → `runOpenCodeAndroidLocal()` (`19:473-519`) → Phase 12 guard `19:475`, AntiGem bridge `19:482`, CLI fallback `19:268-395`. Final `.amsg` appended once at `19:638-645`; `persistSession()` in `finally` `19:658`. Stop is single-button `#sendBtn` (`index.html:449-452`), `csStopActiveRun()` `07:304-308` aborts `ctrl` and denies approval.

Tool path: `execTool()` `09:1148-1273` → `approve()` `07:411` → `/run` `09:283/289` → `MainActivity.localTerminalRun()`.

Native adapter: `CodeSpaceNative.localApiCallAsync` → `bridgeExecutor` → `localApiCall()` route table.

## 3. Source-level defects repaired

1. Routine auto-allow prefix list included `Create Git commit`, `Create local SQLite database`, `Move or rename` — replaced with explicit safe-action allowlist.
2. `/dev/phase15-selftest` could report `secret_env_rejected` passed while `rejected:false` — now throws.
3. `phase14ReconcileTerminals()` counted signalled sessions as stale and deleted metadata even when stop failed — now keeps failed records and reports `ok:false`.
4. Queued messages lost their originating session — queue snapshot now stores `curId`, flush restores it.
5. OpenCode user turn was not persisted until turn end — now persisted immediately after push.
7. SAF tree vs stale `workspace_dir` split-brain in CLI resolver — SAF tree is now authoritative.

## 4. App-level testing

Cannot be performed in this sandbox: no adb/UI automation, no `INJECT_EVENTS`, no screenshot capture. All app-level workflow rows are **BLOCKED**; see `ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md`.
