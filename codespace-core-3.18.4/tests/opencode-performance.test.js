const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..');
const jsPath = path.join(root, 'src-js/19-activitybar-composer.js');
const ktPath = path.resolve(root, '../app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const js = fs.readFileSync(jsPath, 'utf8');
const kt = fs.readFileSync(ktPath, 'utf8');

function loadPollHelper() {
  const match = js.match(/function openCodePollDelayMs\(silenceMs\)\s*\{[\s\S]*?\n\}/);
  assert.ok(match, 'actual OpenCode polling helper must exist');
  const context = {};
  vm.runInNewContext(match[0] + '\nthis.openCodePollDelayMs = openCodePollDelayMs;', context);
  return context.openCodePollDelayMs;
}

test('OpenCode poll cadence stays responsive while output is active', () => {
  const delay = loadPollHelper();
  assert.equal(delay(0), 350);
  assert.equal(delay(1999), 350);
});

test('OpenCode polling backs off during provider silence', () => {
  const delay = loadPollHelper();
  assert.equal(delay(2000), 500);
  assert.equal(delay(9999), 500);
  assert.equal(delay(10000), 800);
  assert.equal(delay(29999), 800);
  assert.equal(delay(30000), 1200);
  assert.equal(delay(300000), 1200);
});

test('poll loop uses the adaptive delay and resets its silence clock on output', () => {
  assert.match(js, /lastActivityAt = Date\.now\(\);/);
  assert.match(js, /setTimeout\(r, openCodePollDelayMs\(Date\.now\(\) - lastActivityAt\)\)/);
});

test('Termux probe cache is success-only and short-lived', () => {
  assert.match(kt, /PROBE_CACHE_MS = 30_000L/);
  assert.match(kt, /SystemClock\.elapsedRealtime\(\)/);
  assert.match(kt, /if \(result\.available\) successfulProbeCache = SystemClock\.elapsedRealtime\(\) to result else successfulProbeCache = null/);
  assert.match(kt, /if \(!termuxPermissionGranted\(context\)\)\s*\{\s*successfulProbeCache = null/);
});

test('Termux install and permission checks occur before using cached probe', () => {
  const start = kt.indexOf('fun probe(context: Context): Probe {');
  const end = kt.indexOf('\n    private fun probeTermux', start);
  const body = kt.slice(start, end);
  const cacheRead = body.indexOf('val cached = successfulProbeCache');
  assert.ok(cacheRead > 0);
  assert.ok(body.indexOf('termuxInstalled(context)') < cacheRead);
  assert.ok(body.indexOf('termuxPermissionGranted(context)') < cacheRead);
});


test('60 seconds of provider silence uses fewer native polling reads than fixed polling', () => {
  const delay = loadPollHelper();
  let elapsed = 0;
  let adaptiveReads = 0;
  while (elapsed < 60000) {
    elapsed += delay(elapsed);
    adaptiveReads++;
  }
  const fixedReads = Math.ceil(60000 / 350);
  assert.equal(adaptiveReads, 72);
  assert.equal(fixedReads, 172);
  assert.ok(adaptiveReads < fixedReads * 0.43);
});
