# Chat Composer and Android Folder Picker Fix

## UI layout

The Android chat composer now follows the supplied reference layout:

- First toolbar row: attachment `+`, Agent/Mode selector, model selector.
- Second toolbar row: permission shield, Think selector, workspace selector, Saver, context meter, engine menu, Send button.
- The engine/context/send controls are nested into the second toolbar row so the CSS grid no longer reserves a separate right-hand column.

## Attachment picker

- The `+` button opens the hidden `<input type="file">` using a direct click handler.
- Selected files are passed to the existing `addFilesToComposer()` flow.
- Added `onShowFileChooser()` to the main Android IDE WebView. The prior handler was only installed on the separate browser WebView, not the WebView hosting the chat composer.
- The native activity result delivers selected URIs back to the WebView through the existing `REQ_FILE` callback.
- File-scheme access remains disabled; content URI access is enabled for user-selected attachments.

## Open Folder behavior

- Tapping Open Folder first shows CodeSpace's folder-source chooser.
- **Browse device storage** opens CodeSpace's built-in folder browser.
- **System picker** explicitly opens Android's system folder picker.
- The built-in folder list also retains a System picker option.
- Canceling or returning from the storage permission screen without granting access now releases the JavaScript folder-picker busy state.

## Verification

Passed checks:

- `node --check app/src/main/assets/codespace-web/js/app.js`
- `node verify-android-touch-interactions.cjs` (13/13)
- `node codespace-core-3.18.4/verify-android-folder-bridge.cjs` (28/28)
- Targeted Node regression tests for composer ordering, attachment flow, Android file chooser wiring, and folder picker selection (5/5)
- Existing related UI, composer queue, and footer tests (23/23)
- HTML parse/ID placement validation and CSS parse validation (0 CSS parse errors)

An Android APK build and on-device tapping test were not run in this environment because the Android SDK/Gradle build toolchain and a connected Android device were not available. The checks above are source-level regression checks, not a substitute for a final test on the user's phone.
