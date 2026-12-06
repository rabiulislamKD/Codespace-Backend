# CodeSpace Android v51.26 — AI Clone & Install entry point

## Scope
Added an **AI Clone & Install** action to every CodeSpace-compatible VS Code Marketplace result. The action sends a structured request to the existing AI chat composer with the selected extension's ID, publisher, version, compatibility/runtime metadata and candidate key.

The AI request instructs the agent to:
- inspect Android Local runtime and existing extension APIs before attempting work;
- prefer the Marketplace VSIX, with an official GitHub repository/release `.vsix` fallback;
- validate package identity, manifest, API compatibility, dependencies and Android native requirements;
- request permissions before network, install and extension-code execution;
- install and activate only through CodeSpace's existing extension manager/host;
- test a declared command or supported feature and inspect actual results;
- stop and report exact missing integration if Android Local cannot perform a step;
- never claim clone/install/activation/test success without observed confirmation.

The existing manual Install action is preserved. The two actions are grouped vertically to fit the compact Android Marketplace cards.

## Root-cause limitation discovered
The v51.25 Agent Server contains working Marketplace and restricted Node extension-host routes, and its existing integration verifiers pass. However, the Android Local API switch in `app/src/main/java/com/codespace/android/MainActivity.kt` does not implement the Marketplace routes used by the frontend (`/ext/marketplace/search`, `/install`, `/installed`, `/node/activate`, asset serving and related host lifecycle routes). Its existing `/ext/package/inspect` handler explicitly reports that package inspection is unavailable locally.

Therefore this update implements the requested AI hand-off button, not a complete Android-local VS Code extension installation runtime. The AI prompt is deliberately designed to detect this and report the blocker instead of falsely claiming an extension was installed. A native Android extension backend/host integration is still required for end-to-end success.

## Files changed
- `codespace-core-3.18.4/src-js/24-vscode-marketplace.js` — AI request construction, metadata hand-off and Marketplace card action.
- `codespace-core-3.18.4/css/07-extras.css` — compact vertical action layout.
- `codespace-core-3.18.4/js/app.js` — rebuilt generated frontend bundle.
- `app/src/main/assets/codespace-web/js/24-vscode-marketplace.js` — Android source mirror.
- `app/src/main/assets/codespace-web/js/app.js` — updated Android frontend bundle.
- `app/src/main/assets/codespace-web/css/07-extras.css` — Android stylesheet mirror.
- `app/build.gradle` — versionCode 31896, versionName 3.19.1-android-v51.26.
- `verify-android-extension-ai-clone.cjs` — focused source/integration assertions.

## Verification
- `node --check` marketplace module — PASS.
- `node --check` generated CodeSpace bundle — PASS.
- `node --check` Android asset bundle — PASS.
- `verify-android-extension-ai-clone.cjs` — 9/9 PASS.
- Existing Marketplace compatibility verifier — 24/24 PASS.
- Existing Agent Server Marketplace integration verifier — 10/10 PASS.
- Existing Node Extension Host verifier — 58/58 PASS.
- Second review confirmed the AI action uses the existing composer `send()` flow, preserves the existing Install action, includes exact selected extension metadata, and does not report install/test success itself.
- Android route audit confirmed the local Marketplace/extension-host endpoints remain absent. This is an explicit blocker, not a passing runtime test.

## Not verified
- Android Gradle/Kotlin compilation and APK build.
- Live Android device/WebView interaction with the new button.
- End-to-end Marketplace download/install/activation on Android Local.
- GitHub release fallback execution on Android Local.

## Next required implementation
Implement the Android Local Marketplace backend and extension host integration (or a safe, verified bridge to the existing restricted host), including download/cache, VSIX inspection/extraction, installed registry, asset serving, Web Worker and Node host lifecycle, command/test APIs, permission gates, uninstall and recovery. Only after that can the requested one-click AI workflow complete end-to-end on Android.
