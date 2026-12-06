const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..', '..');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');

function resultHandler(requestCode) {
  const start = activity.indexOf(`if (requestCode == ${requestCode})`);
  assert.notEqual(start, -1, `${requestCode} handler exists`);
  const next = activity.indexOf('\n        if (requestCode == ', start + 1);
  return activity.slice(start, next === -1 ? activity.indexOf('\n    }\n    override fun onBackPressed', start) : next);
}

test('canceling or completing a browser download releases its one-shot URL', () => {
  const handler = resultHandler('REQ_SAVE');
  assert.match(handler, /val url = pendingDownloadUrl\s+pendingDownloadUrl = null/);
  assert.match(handler, /if \(resultCode == RESULT_OK && target != null && !url\.isNullOrBlank\(\)\)/);
  assert.match(handler, /Could not open the selected save location/);
});

test('canceling or completing screenshot save releases the large Base64 payload', () => {
  const handler = resultHandler('REQ_SCREENSHOT');
  assert.match(handler, /val encodedImage = pendingScreenshot\s+pendingScreenshot = null/);
  assert.match(handler, /if \(resultCode == RESULT_OK && target != null && !encodedImage\.isNullOrBlank\(\)\)/);
  assert.match(handler, /executor\.execute/);
  assert.match(handler, /Could not open the selected screenshot location/);
});

test('activity destruction clears any pending download or screenshot save payload', () => {
  assert.match(activity, /pendingDownloadUrl = null\s+pendingScreenshot = null\s+saveBrowserTabs\(\)/);
});


test('OpenCode cancellation treats zombie/exited /proc states as terminated', () => {
  const runtime = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt'), 'utf8');
  assert.match(runtime, /proc\.known && classifyProcess\(proc\) == "DEAD"/);
  assert.match(runtime, /"Z", "z", "X", "x" -> "DEAD"/);
});
