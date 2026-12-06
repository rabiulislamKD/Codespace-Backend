# CodeSpace Android — Touch-first editor and browser update

This update targets Android touch interaction in the supplied 3.18.4 project.

## Code editor and code viewer

- Keeps native text selection/caret behavior in the editor textarea.
- Enables independent horizontal/vertical touch scrolling and contained overscroll.
- The editor WebView selection toolbar adds Attach to chat alongside Copy, Cut and Paste. Code blocks, diffs and table cells also have a touch context menu in web/PWA mode.
- Editor selection is preserved while the floating action menu is used; cut/paste dispatch input events so the editor's dirty state, syntax highlight and language-server sync remain active.
- Clipboard reads/writes use the Android native clipboard bridge first, with browser clipboard fallback.

## Integrated Android browser

- Uses the Android WebView as the actual Browser panel surface inside the IDE. The Browser tab is not a separate app home screen.
- Synchronizes native WebView bounds with the Browser panel and clips the view to visible scroll/viewport ancestors. It hides under menus/dialogs and returns when those overlays close.
- Native WebView handles page scroll, momentum, touch gestures and pinch zoom; the toolbar remains fixed above the page.
- Android selection action mode provides Attach to chat, Copy, Cut and Paste for selected webpage text and editable fields. Long-pressing generic page elements, links or images provides Attach to chat and copy actions (plus Open image for images).
- Browser page data is not given a privileged JavaScript interface. Attachment payloads are passed back through the app's own WebView bridge.

## Verification

Run from the project root:

```sh
node build-android-web-bundle.cjs
node --check app/src/main/assets/codespace-web/js/app.js
node verify-android-touch-interactions.cjs
node verify-android-browser-agent.cjs
node verify-android-browser-devtools.cjs
```

The source ZIP has not been compiled or installed in AndroidIDE in this environment. Build and test on the target Android device to validate OEM-specific WebView selection/action-mode behavior and touch ergonomics.
