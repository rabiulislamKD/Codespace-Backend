# CodeSpace Android Terminal — Clean Screen Fix v51.15

## Scope
Android terminal fallback cleanup and regression verification. The existing Android native PTY bridge, terminal input UI, and Termux-style extra keys were retained; no second PTY implementation or duplicate input control was introduced.

## Root cause
When xterm.js could not load, `17-terminal.js` rendered PTY output in a plain `<pre>`. The previous fallback removed only a subset of ANSI sequences and normalized carriage returns. It did not remove Unicode box-drawing glyphs or isolate alternate-screen/full-screen applications, so terminal redraw fragments could accumulate in the transcript.

## Changes
- Expanded fallback sanitization to remove OSC/DCS/APC/PM/SOS strings, CSI and single-character ESC controls, non-display C0 controls, and Unicode box-drawing characters.
- Removes border-only lines after sanitization to avoid blank border rows cluttering output.
- Detects DEC alternate-screen mode switches (`?47`, `?1047`, `?1049`) and suppresses full-screen redraw frames in the plain-text fallback. Displays a clear notice that full-screen terminal interfaces need the xterm renderer.
- Handles alternate-screen mode markers split across separate PTY reads.
- Clears the fallback alternate-screen tracking state if xterm later mounts.
- Rebuilt generated JS bundles and synchronized the canonical terminal module into Android assets.
- Bumped Android app metadata to `3.19.1-android-v51.15`, versionCode `31885`.

## Verification
- Terminal-related Node tests: **39/39 passed**.
- Android terminal source verifier: **19/19 passed**.
- JavaScript syntax checks passed for canonical terminal module, Android terminal module, desktop bundle, and Android bundle.
- Canonical terminal module and Android asset copy are byte-identical.
- Desktop and Android generated bundles are byte-identical.

## Known blocker / not verified
- `@xterm/xterm@6.0.0` and `@xterm/addon-fit@0.10.0` are pinned in the manifest but are not installed in this workspace.
- `build-android-web-bundle.cjs` generated and synchronized the JS bundles, then exited with the expected missing-xterm-package error before vendor assets could be copied.
- `verify-android-terminal-assets.cjs` therefore fails its package/vendor-presence checks. The APK still does not contain xterm.js, xterm.css, FitAddon, or their license files.
- A package download attempt timed out.
- No Gradle wrapper / Android SDK build was available in this workspace. No APK build, emulator test, or physical-device test was performed.

## Practical status
The existing native PTY and basic command input path remain in place; source-level tests cover typing, deletion, Enter, key controls, ordered PTY writes, and the Android terminal bridge endpoints. Ordinary shell commands should be testable when the installed APK's native PTY ABI probe reports available. This source review does not prove execution on the user's device.

Full-screen interactive programs such as OpenCode, vim, and other alternate-screen TUIs are **not considered complete** until the xterm vendor assets are installed, bundled, and tested in Android WebView. The plain-text fallback now fails visibly and cleanly instead of displaying broken box-drawing frames.
