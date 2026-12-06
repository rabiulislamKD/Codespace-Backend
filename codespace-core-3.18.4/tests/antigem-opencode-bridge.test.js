'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');

test('v47.7: packaged bridge is the verified pinned Android ARM64 build', () => {
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const buf = fs.readFileSync(bin);
  assert.equal(crypto.createHash('sha256').update(buf).digest('hex'), '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
  assert.equal(buf[4], 2, 'ELF64');
  assert.equal(buf[5], 1, 'little endian');
  assert.equal(buf.readUInt16LE(18), 183, 'AArch64');
  assert.equal(buf.toString('latin1', 0, 4), '\x7fELF');
});

test('v47.7: Android supervisor binds loopback and rebuilds the dynamic auth header', () => {
  const s = read('app/src/main/java/com/codespace/android/AndroidAntiGemOpenCodeBridge.kt');
  assert.match(s, /PORT = 18764/);
  assert.match(s, /http:\/\/127\.0\.0\.1:\$PORT/);
  assert.match(s, /"x-ag" \+ token \+ "_9qx"/);
  assert.match(s, /SecureRandom\(\)/);
  assert.doesNotMatch(s, /x-codeium-csrf-token/);
  assert.match(s, /getSharedPreferences\(PREFS/);
  assert.match(s, /startEvents\(sessionId/);
  assert.match(s, /line\.startsWith\("data:"\)/);
  assert.match(s, /line\.isEmpty\(\)/);
  assert.match(s, /!eventSessions\.contains\(sid\)\) return false/); // per-session filter in dispatchEvent
  assert.match(s, /fun stopEvents\(sessionId: String\? = null\)/);
  assert.match(s, /while \(eventActive\.get\(\) && generation == eventGeneration\)/);
  assert.match(s, /SSE_READ_TIMEOUT_MS = 45_000/);
  assert.match(s, /bridge\.event-stream\.reconnecting/);
});

test('v47.7: local API routes expose status/start/call/events without changing the UI', () => {
  const m = read('app/src/main/java/com/codespace/android/MainActivity.kt');
  for (const route of [
    '/opencode/bridge/status', '/opencode/bridge/start', '/opencode/bridge/stop',
    '/opencode/bridge/call', '/opencode/bridge/events/start', '/opencode/bridge/events/stop'
  ]) assert.ok(m.includes('"' + route + '"'), 'missing route ' + route);
  assert.match(m, /antiGemResolveWorkspace\(\)/);
  assert.match(m, /appWeb\.evaluateJavascript/);
  assert.match(m, /window\.__csAntiGemEvent/);
  assert.match(m, /\/opencode\/run/); // untouched CLI compatibility path
});

test('v47.7: chat client uses real sessions, SSE, permission replies and cancellation', () => {
  const j = read('codespace-core-3.18.4/src-js/29-antigem-native.js');
  assert.match(j, /\/opencode\/bridge\/start/);
  assert.match(j, /POST', '\/session'/);
  assert.match(j, /\/prompt'/);
  assert.match(j, /\/session\?limit=200&parentID=null/);
  assert.match(j, /await agyGetSession\(run\.sid\)/);
  assert.match(j, /\/permission\/' \+ encodeURIComponent\(id\) \+ '\/reply'/);
  assert.match(j, /\/interrupt'/);
  assert.match(j, /session\.text\.delta/);
  assert.match(j, /permission\.asked/);
  assert.match(j, /sid !== run\.sid\) return/);
  assert.doesNotMatch(j, /\bfake\b|mock response|fabricated/i);
  const c = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
  assert.doesNotMatch(c, /window\.runOpenCodeAntiGemNative/, 'ordinary Android chat must not route through the separate bridge');
  assert.match(c, /termux-opencode-run-direct/);
  assert.match(c, /runOpenCodeAndroidLocalOnce\(text, sess\)/);
  assert.match(c, /runOpenCodeAndroidLocal\(fullPrompt, sess\)/);
});

test('v47.7: GPL provenance, license, notices and reproducible build are present', () => {
  const u = read('third_party/antigem-opencode/UPSTREAM.md');
  const n = read('third_party/antigem-opencode/NOTICE.txt');
  const l = read('third_party/antigem-opencode/LICENSE');
  const b = read('scripts/build-antigem-opencode-android.sh');
  const g = read('app/build.gradle');
  assert.match(u, /3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed/);
  assert.match(n, /GNU General Public License/);
  assert.match(l, /GNU GENERAL PUBLIC LICENSE/);
  assert.match(l, /Version 3, 29 June 2007/);
  assert.match(b, /go 1\.26\.5|go1\.26\.5/);
  assert.match(b, /3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed/);
  assert.match(g, /buildAntiGemOpenCodeGplArchive/);
  assert.match(g, /1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014/);
  assert.ok(fs.existsSync(path.join(root, 'third_party/antigem-opencode/agy_ide_bridge/go.mod')));
  assert.ok(fs.existsSync(path.join(root, 'third_party/antigem-opencode/agy_ide_bridge/main.go')));
});
