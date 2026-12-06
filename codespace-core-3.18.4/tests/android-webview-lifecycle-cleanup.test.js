'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const mainPath = path.join(__dirname, '..', '..', 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'MainActivity.kt');
const main = fs.readFileSync(mainPath, 'utf8');

function blockAfter(source, marker) {
  const start = source.indexOf(marker);
  assert.notEqual(start, -1, `missing source marker: ${marker}`);
  const open = source.indexOf('{', start);
  let depth = 0;
  let quote = null;
  let escaped = false;
  for (let i = open; i < source.length; i++) {
    const ch = source[i];
    if (quote) {
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'" || ch === '`') { quote = ch; continue; }
    if (ch === '{') depth++;
    else if (ch === '}' && --depth === 0) return source.slice(start, i + 1);
  }
  throw new Error(`unclosed source block: ${marker}`);
}

test('WebView disposal detaches Activity-owned callbacks and destroys the view', () => {
  const release = blockAfter(main, 'private fun releaseWebView(');
  assert.match(release, /onAttachSelection\s*=\s*null/);
  assert.match(release, /setOnCreateContextMenuListener\(null\)/);
  assert.match(release, /removeJavascriptInterface\(javascriptInterfaceName\)/);
  assert.match(release, /web\.parent as\? ViewGroup\)\?\.removeView\(web\)/);
  assert.match(release, /setWebChromeClient\(null\)/);
  assert.match(release, /webViewClient\s*=\s*WebViewClient\(\)/);
  assert.match(release, /removeAllViews\(\)/);
  assert.match(release, /destroy\(\)/);
});

test('closing browser tabs routes through the shared WebView disposal path', () => {
  const close = blockAfter(main, 'private fun closeAllBrowserTabs()');
  assert.match(close, /browserTabs\.toList\(\)\.forEach\s*\{\s*w\s*->\s*releaseWebView\(w\)\s*\}/);
  const tabs = blockAfter(main, 'private fun updateTabBar()');
  assert.match(tabs, /releaseWebView\(w\)/);
});

test('Activity destruction cancels queued browser polling and releases the native bridge', () => {
  const destroy = blockAfter(main, 'override fun onDestroy()');
  assert.match(destroy, /activityDestroyed\s*=\s*true/);
  assert.match(destroy, /browserAgentHandler\.removeCallbacksAndMessages\(null\)/);
  assert.match(destroy, /fileCallback\?\.onReceiveValue\(null\)/);
  assert.match(destroy, /releaseWebView\(appWeb,\s*"CodeSpaceNative"\)/);
});

test('browser-agent polling cannot reschedule after Activity destruction', () => {
  const waitFor = blockAfter(main, '@JavascriptInterface fun browserAgentWaitFor(');
  assert.match(waitFor, /if\s*\(activityDestroyed\s*\|\|\s*!browserAgentArgs/);
  assert.match(waitFor, /if\s*\(activityDestroyed\s*\|\|\s*finished\.get\(\)\)\s*return/);
  assert.match(waitFor, /else if\s*\(!activityDestroyed\)\s*browserAgentHandler\.postDelayed/);
  assert.match(waitFor, /if\s*\(!activityDestroyed\)\s*browserAgentHandler\.post/);
});
