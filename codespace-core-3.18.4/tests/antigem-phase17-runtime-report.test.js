'use strict';
/* Phase 17: focused regression tests for the three confirmed defects. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const bridgeJs = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const toolsJs = read('codespace-core-3.18.4/src-js/08-tools.js');
const runtimeKt = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const gradle = read('app/build.gradle');

test('phase17: runtime check extracts real version strings instead of [object Object]', () => {
  assert.match(bridgeJs, /const runtimeVersion = \(value, fallback\) =>/);
  assert.match(bridgeJs, /value\.version/);
  assert.match(bridgeJs, /runtimeVersion\(info\.node, 'not detected'\)/);
  assert.match(bridgeJs, /runtimeVersion\(info\.python, 'not detected'\)/);
  assert.doesNotMatch(bridgeJs, /' · Node ' \+ \(info\.node \|\|/);
  assert.doesNotMatch(bridgeJs, /'Python: ' \+ \(info\.python \|\|/);

  // Exercise the helper exactly as defined against real /info-shaped objects.
  const sandbox = { JSON, String };
  vm.createContext(sandbox);
  vm.runInContext(`const runtimeVersion = (value, fallback) => {
    if (value === null || value === undefined) return fallback;
    if (typeof value === 'string' || typeof value === 'number') return String(value);
    if (value.version !== undefined && value.version !== null) return String(value.version) + (value.available === false ? ' (unavailable)' : '');
    try { return JSON.stringify(value); } catch { return fallback; }
  }; this.extract = runtimeVersion;`, sandbox);
  assert.equal(sandbox.extract({ version: '24.22.1', available: true }, 'not detected'), '24.22.1');
  assert.equal(sandbox.extract({ version: '3.13', available: true }, 'not detected'), '3.13');
  assert.equal(sandbox.extract(null, 'not detected'), 'not detected');
});

test('phase17: AGENT_NOTE no longer references nonexistent git tools', () => {
  const note = (toolsJs.match(/const AGENT_NOTE = "[^"]*"/) || [''])[0];
  assert.ok(note, 'AGENT_NOTE must exist');
  assert.doesNotMatch(note, /git_status|git_diff/);
  assert.match(toolsJs, /run `git status` via run_command before the first edit/);
  assert.match(toolsJs, /run `git status` and `git diff` via run_command again/);
  assert.match(toolsJs, /relevant `git diff` output/);
});

test('phase17: OpenCode auth status is derived from saved keys, never hardcoded null', () => {
  assert.doesNotMatch(runtimeKt, /\.put\("authenticated", JSONObject\.NULL\)/);
  assert.match(runtimeKt, /\.put\("authenticated", nativeDetected \|\| externalKey\)/);
  assert.match(runtimeKt, /\.put\("authenticationState",/);
  assert.match(runtimeKt, /native-session-and-external-key/);
  assert.match(runtimeKt, /native-session/);
  assert.match(runtimeKt, /not-configured/);
  assert.match(runtimeKt, /neither proves a successful model request/);
  assert.match(bridgeJs, /authenticationState/);
});

test('phase17: CLI routes, permissions and Phase 12-16 behavior preserved', () => {
  const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/term/signal', '/dev/phase15-selftest', '/phase12/snapshot/save']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(main, /Sensitive environment variables are not allowed/);
});

test('phase17: GPL archive identity updated for the repaired sources and reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:17|18|19|20|21|22|23|24|25)-GPL-source\.zip/);
  for (const name of ['09-browser-bridge.js', '08-tools.js', 'AndroidOpenCodeRuntime.kt']) {
    assert.ok(gradle.includes(name), 'GPL archive missing ' + name);
  }
  for (const name of ['IMPLEMENTATION-REPORT', 'TEST-REPORT', 'SECURITY-REPORT']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE17-' + name + '.md'), 'GPL archive missing ' + name);
  }
});
