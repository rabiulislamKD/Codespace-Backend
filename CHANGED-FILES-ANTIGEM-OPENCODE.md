# Added / changed files — v47.7 AntiGem OpenCode integration

## Added

* `app/src/main/java/com/codespace/android/AndroidAntiGemOpenCodeBridge.kt`
  — loopback supervisor/client, token, binary staging, status/start/stop,
  typed API calls, SSE with reconnect, loopback-only checks.
* `codespace-core-3.18.4/src-js/29-antigem-native.js`
  — real bridge session/list/get/create, model, prompt, SSE event handling,
  permission replies, interrupt, transcript extraction and CLI fallback.
* `codespace-core-3.18.4/tests/antigem-opencode-bridge.test.js`
  — static provenance, security, route and artifact tests.
* `scripts/build-antigem-opencode-android.sh`
  — reproducible pinned Go 1.26.5 ARM64 build.
* `third_party/antigem-opencode/**`
  — pinned upstream Go bridge source, upstream Android API reference sources,
  GPL license, provenance and notices.
* `app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so`
  — verified Android ARM64 binary.
* `UPSTREAM.md`, `NOTICE.txt`, `GPL-COMPLIANCE.md`, `UPSTREAM.md` under third_party.
* This document, `BUILD-AND-INSTALL-ANTIGEM-OPENCODE.md`,
  `TEST-REPORT-ANTIGEM-OPENCODE.md`, `KNOWN-ISSUES-ANTIGEM-OPENCODE.md`,
  `ANTIGEM-OPENCODE-INTEGRATION-STATUS.md`.

## Changed

* `app/src/main/java/com/codespace/android/MainActivity.kt`
  — added the six `/opencode/bridge/*` local routes, canonical workspace
  resolution and WebView event forwarding. No UI views changed.
* `codespace-core-3.18.4/src-js/19-activitybar-composer.js`
  — existing local OpenCode dispatch now tries the real native bridge before
  the untouched CLI adapter. No visual/composer logic changed.
* `codespace-core-3.18.4/tests/android-parity-preservation.test.js`
  — expected module count updated from 29 to 30 for the added bridge module.
* `app/build.gradle`
  — bridge verification task and GPL corresponding-source archive task.
* `app/src/main/assets/codespace-web/js/app.js`
  — regenerated from 30 source modules.

## Preserved unchanged

* Original v47.7 source archive and all prior version artifacts.
* `/opencode/run`, `/opencode/run/read`, `/opencode/run/cancel`,
  `/opencode/run/probe` and `--standalone --format json` CLI compatibility.
* Single composer button, settings, panels, session list, provider/model rules,
  permission UI, quota/error handling and Free/Paid behavior.
