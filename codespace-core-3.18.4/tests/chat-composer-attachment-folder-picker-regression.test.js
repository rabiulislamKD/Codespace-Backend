'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.join(__dirname, '..', '..');
const html = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/index.html'), 'utf8');
const css = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/css/08-layout.css'), 'utf8');
const js = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const kt = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');

const countId = id => (html.match(new RegExp(`id="${id}"`, 'g')) || []).length;

test('composer has exactly one attachment button and file input', () => {
  assert.equal(countId('attachBtn'), 1);
  assert.equal(countId('attachInput'), 1);
  assert.match(html, /<button id="attachBtn"[\s\S]*?<input id="attachInput"[^>]*hidden/);
});

test('toolbar controls are in the reference screenshot order and correct rows', () => {
  const top = html.slice(html.indexOf('<div class="crow crow-top">'), html.indexOf('<div class="crow crow-bot">'));
  const bottom = html.slice(html.indexOf('<div class="crow crow-bot">'), html.indexOf('</div>\n        </div>\n      </div>\n    </div>\n  </section>', html.indexOf('<div class="crow crow-bot">')));
  for (const [a, b] of [['attachBtn', 'modeSel'], ['modeSel', 'provQuick']]) assert.ok(top.indexOf(`id="${a}"`) < top.indexOf(`id="${b}"`));
  const ids = ['permWrap', 'thinkSel', 'sandboxSel', 'saverBtn', 'ctxRing', 'routeBtn', 'sendBtn'];
  for (let i = 0; i < ids.length - 1; i++) assert.ok(bottom.indexOf(`id="${ids[i]}"`) < bottom.indexOf(`id="${ids[i + 1]}"`), `${ids[i]} should precede ${ids[i + 1]}`);
  assert.match(css, /#composer \.cbox\{[\s\S]*?grid-template-columns:minmax\(0,1fr\)!important/);
  assert.match(css, /#composer \.crow-bot>\.sendSlot\{display:flex!important/);
});

test('plus button opens the hidden input and selected files enter the attachment tray flow', () => {
  assert.match(js, /\$\('attachBtn'\)\.onclick\s*=\s*\(\)\s*=>\s*\$\('attachInput'\)\.click\(\)/);
  assert.match(js, /\$\('attachInput'\)\.onchange\s*=\s*async\s+e\s*=>/);
  assert.match(js, /await addFilesToComposer\(files\)/);
  assert.match(js, /await addFilesToComposer\(files\)/);
});

test('main Android IDE WebView handles HTML file chooser results', () => {
  const mainWebView = kt.slice(kt.indexOf('appWeb = WebView(this).apply'), kt.indexOf('webViewClient = object : WebViewClient()', kt.indexOf('appWeb = WebView(this).apply')));
  assert.match(mainWebView, /onShowFileChooser\(/);
  assert.match(mainWebView, /fileCallback = callback/);
  assert.match(mainWebView, /startActivityForResult\(Intent\.createChooser\(intent, "Attach files"\), REQ_FILE\)/);
  assert.match(kt, /if \(requestCode == REQ_FILE\)/);
  assert.match(mainWebView, /settings\.allowContentAccess = true/);
  assert.match(mainWebView, /settings\.allowFileAccess = false/);
});

test('Open Folder presents CodeSpace browsing first and exposes System picker as an explicit choice', () => {
  const start = kt.indexOf('private fun chooseWorkspaceFolder()');
  const end = kt.indexOf('private fun chooseWorkspaceFolderDevice()', start);
  const chooser = kt.slice(start, end);
  assert.match(chooser, /setTitle\("Open workspace folder"\)/);
  assert.match(chooser, /setPositiveButton\("Browse device storage"\)/);
  assert.match(chooser, /setNeutralButton\("System picker"\)/);
  const listStart = kt.indexOf('private fun showDeviceFolderPicker');
  const listEnd = kt.indexOf('private fun setWorkspaceFolder', listStart);
  const list = kt.slice(listStart, listEnd);
  assert.match(list, /setNeutralButton\("System picker"\)/);
  assert.match(list, /cancelled = true/);
});
