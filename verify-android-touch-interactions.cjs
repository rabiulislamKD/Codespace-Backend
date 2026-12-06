'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root,p),'utf8');
const activity=read('app/src/main/java/com/codespace/android/MainActivity.kt');
const editor=read('codespace-core-3.18.4/src-js/15-editor.js');
const attach=read('codespace-core-3.18.4/src-js/21-palette-attachments.js');
const bundle=read('app/src/main/assets/codespace-web/js/app.js');
const editorCss=read('app/src/main/assets/codespace-web/css/04-editor.css');
const browserCss=read('app/src/main/assets/codespace-web/css/06-panels.css');
const tests=[
 ['Android Browser uses a native WebView in the integrated IDE panel',editor.includes('ANDROID_NATIVE_BROWSER')&&editor.includes('CodeSpaceNative.setBrowserBounds')],
 ['Android browser viewport bounds update on layout, resize, scroll and overlays',editor.includes('ResizeObserver(sync)')&&editor.includes("window.addEventListener('scroll', sync, true)")&&editor.includes('MutationObserver(soon)')],
 ['Browser page scrolling remains native and independently scrollable',activity.includes('isNestedScrollingEnabled = true')&&activity.includes('OVER_SCROLL_IF_CONTENT_SCROLLS')&&browserCss.includes('touch-action:pan-x pan-y')],
 ['Mobile browser supports pinch zoom without desktop zoom controls',activity.includes('settings.setSupportZoom(true)')&&activity.includes('settings.displayZoomControls = false')],
 ['Browser selection action mode adds Attach to chat',activity.includes('private fun installSelectionActionMode(web: WebView)')&&activity.includes('installSelectionActionMode(this)')&&activity.includes('menu.add(0, 0x4353, 10, "Attach to chat")')],
 ['Browser text selection supports textarea/input selection ranges',activity.includes('a.selectionStart||0,a.selectionEnd||0')],
 ['Long-press links and images offers Attach to chat and Copy address',activity.includes('setOnCreateContextMenuListener')&&activity.includes('menu.add("Attach to chat")')&&activity.includes('menu.add("Copy address")')&&activity.includes('put("kind", if (isImage) "image" else "link")')],
 ['Browser attachments are delivered to the CodeSpace chat attachment tray',activity.includes('attachBrowserElement(payload)')&&attach.includes('window.CodeSpaceReceiveBrowserAttachment = addBrowserAttachment')],
 ['Editor selection has touch-friendly native selection handles and scroll',editorCss.includes('-webkit-user-select:text')&&editorCss.includes('-webkit-overflow-scrolling:touch')&&editorCss.includes('touch-action:pan-x pan-y')],
 ['Editor/code viewer long-press menu offers Attach, Copy, Cut and Paste',attach.includes("['Attach to chat','attach'")&&attach.includes("['Copy','copy'")&&attach.includes("['Cut','cut'")&&attach.includes("['Paste','paste'")],
 ['Editor clipboard operations use the Android native clipboard bridge',attach.includes('CodeSpaceNative.clipboardWrite')&&attach.includes('CodeSpaceNative.clipboardRead')&&activity.includes('fun clipboardWrite')&&activity.includes('fun clipboardRead')],
 ['Cut and paste preserve textarea selection and dispatch input events',attach.includes("target.setRangeText('',target.selectionStart,target.selectionEnd,'start')")&&attach.includes("target.setRangeText(value,a,b,'end')")&&attach.includes("new Event('input',{bubbles:true})")],
 ['Generated Android JS bundle includes canonical touch and browser integration code',bundle.includes('cs-touch-context')&&bundle.includes('syncAndroidBrowserBounds')&&bundle.includes('CodeSpaceReceiveBrowserAttachment')&&bundle.includes('CodeSpaceReceiveEditorSelection')]
];
let failed=0; for(const [name,ok] of tests){console.log(`${ok?'PASS':'FAIL'} ${name}`);if(!ok)failed++;}
console.log(`\n${tests.length-failed}/${tests.length} Android touch interaction checks passed`); if(failed)process.exit(1);
