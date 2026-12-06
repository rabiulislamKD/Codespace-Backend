# CodeSpace Android Terminal — v51.16 Full Source Repair Report

## Release

- App version: `3.19.1-android-v51.16`
- Android `versionCode`: `31886`
- Base source: `CodeSpace-Android-Terminal-Clean-Screen-v51.15-Partial.zip`
- Scope: Android terminal path only. The existing native PTY was retained; no second terminal process implementation was introduced.

## Work completed

### 1. Real terminal renderer is now part of the Android APK build graph

The prior source used an inline text fallback when the xterm vendor files were absent. That fallback can remove escape sequences and box-drawing noise, but cannot emulate cursor addressing, alternate screen buffers, terminal resize, or interactive full-screen programs.

The Android Gradle build now stages the browser distributions of:

- `@xterm/xterm` `6.0.0`
- `@xterm/addon-fit` `0.11.0`

The exact npm tarballs are pinned to SHA-512 integrity values in `app/build.gradle`. `prepareTerminalAssets` downloads the tarballs from the official npm registry, verifies their hashes before extraction, checks the expected browser JS/CSS files, copies the license notices, and places the files under the generated Android asset root. Both `preBuild` and Android asset merge tasks depend on this task. The application does not fetch xterm from a CDN at runtime.

The normal JS bundler no longer tries to copy xterm from `node_modules`; Gradle is the single source of vendor files for Android APK packaging. This avoids the previous mismatch where the JavaScript builder failed despite the Android project already having a vendor-asset task.

### 2. Android asset loading is routed correctly

When `CodeSpaceNative` is present and the IDE page uses `file:` protocol, xterm assets load from:

`file:///android_asset/codespace-web/vendor/`

This remains true when the user selects a remote agent/sandbox bridge. The terminal renderer is an APK resource and must not be fetched from that remote bridge URL.

The loader waits for `xterm.css` before loading `xterm.js` and `addon-fit.js`, validates both browser globals, shares concurrent loads, and clears failed load promises so a later attempt can retry. A failed renderer mount now removes partial DOM and leaves the native PTY session usable through the fallback rather than aborting terminal startup.

### 3. PTY input and screen reliability

The existing Android `NativePty` / `forkpty()` implementation remains the only interactive shell process path. Source review confirms:

- a controlling PTY is created for the selected Android shell;
- `TERM=xterm-256color` and `COLORTERM=truecolor` are passed to the child;
- writes are complete-write loops in JNI, including retry on `EINTR`;
- terminal resize reaches the kernel PTY window size;
- output is decoded with a stateful UTF-8 decoder across read boundaries;
- output, input size, process count, and terminal dimensions are bounded;
- process groups are stopped and cleaned up when requested or when the Activity is destroyed.

The browser input queue now treats a permission-denied or failed bridge write as a failed write instead of silently acknowledging it. It preserves ordering, reports the error in the terminal, and avoids unhandled rejected promises from keyboard callbacks.

### 4. Controls and fallback behavior

The existing text-only Termux-style key strip is retained and includes `ESC`, `CTRL`, `ALT`, `TAB`, arrows, `HOME`, `END`, `PGUP`, `PGDN`, `INS`, and `DEL`.

When the renderer is unavailable, the fallback continues to remove ANSI control sequences and stray Unicode box-drawing characters from ordinary output. It suppresses alternate-screen redraw fragments and gives an explicit notice that full-screen interfaces require the xterm renderer. This fallback is intentionally not described as a full terminal emulator.

### 5. Regression coverage and release metadata

The canonical terminal module and Android mirror are synchronized. Desktop and Android browser bundles were rebuilt from the source manifest and are byte-identical. Release metadata was advanced to v51.16. Stale source tests that hard-coded the earlier release number or source-module count were updated to track the manifest/current release, and the reviewed terminal source changes were added to the phase-26 intentional-change allow-list.

## Verification performed

| Check | Result |
|---|---:|
| Full CodeSpace Node test suite (`node --test --test-force-exit tests/*.test.js`) | 755 passed, 2 skipped, 0 failed (757 total) |
| Focused terminal / fallback / input / extra-key / polling / parity tests | 41 passed, 0 failed |
| Android terminal asset/source verifier | 29 passed, 0 failed, 1 informational note |
| Android PTY/native source verifier | 36/36 passed |
| Android terminal source verifier | 19/19 passed |
| JavaScript syntax check for terminal module | Passed |
| Desktop/Android generated JS bundles | Byte-identical (1,091,500 bytes each) |
| Canonical/Android terminal module copies | Byte-identical |
| Source ZIP integrity | Verified after packaging |

The tests include explicit cases for permission-denied PTY input, ordered keystroke batching, Enter, Backspace, IME de-duplication, extra-key escape sequences, Android-local xterm asset selection while using a remote bridge, stylesheet/script load order, xterm mounting and resize fitting, failed mount cleanup, and box-drawing/alternate-screen fallback suppression.

## What could not be device-validated here

This environment does not contain `gradle`, a Gradle wrapper, `sdkmanager`, `adb`, Groovy, or an Android SDK/NDK installation. The source archive's `local.properties` points to a Windows SDK path not present here. Therefore:

- no Android Gradle build or APK was produced;
- the Gradle `prepareTerminalAssets` download task was not executed;
- the actual xterm vendor files are not present in this source ZIP or the local generated-assets directory;
- no Android WebView launch, Infinix/device test, or live OpenCode/Vim full-screen test was possible.

The source is configured to download and hash-verify the vendor files during APK `preBuild`. That build step requires access to `registry.npmjs.org`. If the build computer is offline or the registry cannot be reached, Gradle will fail clearly rather than create an APK with a falsely complete terminal. The source package omits the machine-specific ignored `local.properties`; keep or create the SDK path for the machine used to build the APK.

## Device acceptance checklist

After building and installing the APK on Android, verify:

1. Start Android Local terminal and run `echo CODESPACE_PTY_OK`; confirm the output appears and Enter executes immediately.
2. Run `stty size`; resize the terminal panel and rotate the device; confirm the reported rows/columns change.
3. Run `clear`, then `printf 'one\\ntwo\\n'`; confirm old frames do not remain on screen.
4. Test `CTRL+C` against a foreground long-running command, plus `TAB`, arrow keys, `HOME`, `END`, `PGUP`, `PGDN`, `INS`, and `DEL`.
5. Launch a terminal full-screen program such as OpenCode or another installed TUI. Confirm redraws, cursor movement, scrolling and resize work without fragments accumulating.
6. Switch terminal tabs, background/resume the app, stop a terminal, and start a new one.

**Status:** the Android terminal source integration and regression fixes are complete. Final APK packaging and physical-device acceptance remain unverified until an Android build environment with registry access and a test device is used.

## External package references

- https://www.npmjs.com/package/@xterm/xterm
- https://www.npmjs.com/package/@xterm/addon-fit
- https://xtermjs.org/docs/
