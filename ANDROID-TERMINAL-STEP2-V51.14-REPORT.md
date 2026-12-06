# Android Terminal Step 2 — v51.14 Source Review

## Scope
Android terminal renderer integration only. Existing native Android PTY/JNI bridge, direct prompt input, Termux-style extra keys, command approval, shell execution, and terminal lifecycle were retained. No second PTY, shell, terminal server, or input composer was introduced.

## Findings from v51.13
- The terminal JavaScript already had an xterm.js + FitAddon loader and renderer mount path.
- `build-android-web-bundle.cjs` copied xterm assets only when `node_modules` happened to exist; otherwise it warned and silently produced an Android bundle that used the reduced inline renderer.
- The source ZIP had no `node_modules`, no xterm vendor assets, and no npm lockfile.
- The xterm loading promise retained a resolved `false` after a failed asset request, so later attempts could never retry during the same WebView lifetime.

## Changes
1. Pinned `@xterm/xterm` to `6.0.0` and `@xterm/addon-fit` to `0.10.0`. The xterm 6.0.0 release compatibility matrix explicitly lists addon-fit 0.10.0.
2. Changed Android bundle generation to fail closed when the exact packages, expected distribution files, or browser globals/styles are missing. This prevents a build from silently appearing successful while omitting the full terminal renderer.
3. Added `verify:android-terminal-assets` and `verify-android-terminal-assets.cjs` to validate package pins, installed versions, all copied vendor files, and their expected browser-facing contents.
4. Fixed the xterm asset loader so failed requests clear the cached loading promise and can be retried. It avoids duplicate stylesheet insertion and removes failed script elements.
5. Rebuilt the canonical and Android standalone terminal JS copies and regenerated the combined desktop/Android JS bundles from the canonical manifest.

## Verification
- Android terminal source verifier: **19/19 passed**.
- Focused terminal regression tests: **28/28 passed**.
- JavaScript syntax checks: passed for the changed terminal module, bundle builder, and asset verifier.
- Canonical terminal module and Android standalone copy: byte-identical.
- Added regression test: a failed xterm script load can be retried and subsequently loads the core and FitAddon.

## Not verified / remaining blocker
- The ZIP has no installed npm dependencies and this environment cannot resolve `registry.npmjs.org`; therefore xterm.js and FitAddon distribution files could not be downloaded or staged into `app/src/main/assets/codespace-web/vendor/`.
- The bundle builder now correctly stops with a clear missing-dependency error rather than silently shipping the inline fallback.
- Consequently, **the xterm renderer is not yet present in the packaged Android assets**. Run `npm install` in `codespace-core-3.18.4`, then `node build-android-web-bundle.cjs` and `node verify-android-terminal-assets.cjs` to stage and verify the vendor assets.
- No Gradle wrapper or configured Android SDK was present in this environment. No APK build, emulator test, or physical-device test was performed.

## Independent second review
- Existing PTY/JNI lifecycle and Android bridge endpoints were not modified.
- Existing direct prompt input and Termux-style extra-key controls were preserved; the test suite confirms Enter sends carriage return directly to the PTY and extra keys map to the expected escape/control sequences.
- Retry behavior only resets the failed asset-load promise; it does not create another terminal session or duplicate the PTY.
- The build now fails explicitly if required renderer dependencies/assets are missing, avoiding a false-positive “complete” Android build.
- Remaining acceptance gate: install and stage the pinned vendor assets, pass the asset verifier, then validate rendering, input, resize, ANSI colors/control sequences, scrollback, and terminal session switching on Android WebView/device.
