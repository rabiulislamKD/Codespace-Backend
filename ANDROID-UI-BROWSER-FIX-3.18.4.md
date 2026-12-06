# CodeSpace Android 3.18.4 — UI and Browser Repair

## Changes
- Android now launches the CodeSpace IDE WebView as the home screen. The old standalone browser-first shell and its duplicate navigation buttons were removed.
- The native Android WebView is now positioned over the CodeSpace Browser tab, using measured panel bounds. Browser navigation, back, forward and reload controls are connected to that WebView. Website scrolling therefore uses native WebView touch scrolling.
- The default hidden browser tab is `about:blank`; opening CodeSpace no longer launches a public website in the foreground or background.
- File > Open Folder now calls Android's Storage Access Framework folder picker, persists read/write tree permission, and refreshes the workspace bridge after selection.
- Added a compact tool dock below the chat composer for Open Folder, Providers, Extensions, Tools, Skills and Browser.
- Mobile activity icons are hidden from the crowded top edge; the compact File/Edit/Selection/View/Go/Run/Terminal/Debug/Help menu remains the primary navigation.
- Composer rows reflow on narrow screens; controls wrap rather than overlap. Browser preview touch scrolling is enabled for iframe modes as well.
- Updated AndroidIDE-compatible CMake configuration for NDK 27.2 and C++20, matching the reported AndroidIDE toolchain requirements.

## Files changed
- `app/src/main/java/com/codespace/android/MainActivity.kt`
- `app/src/main/assets/codespace-web/index.html`
- `app/src/main/assets/codespace-web/js/app.js`
- `app/src/main/assets/codespace-web/css/07-extras.css`
- `app/build.gradle`
- `app/src/main/cpp/CMakeLists.txt`

## Verification performed in this environment
- `node --check app/src/main/assets/codespace-web/js/app.js` — passed.
- Python HTML parser on `index.html` — passed.
- CSS brace-balance check across bundled stylesheets — passed.
- Android Gradle build/device test — not run here; this environment has no Gradle executable/wrapper or Android SDK.

## AndroidIDE note
This ZIP is based on the supplied source archive. It does not contain the separately cross-compiled ARM64 JNI libraries or the local AndroidIDE `local.properties` / AAPT2 override from the APK build you reported. Keep those local build artifacts/settings when building on your device.
