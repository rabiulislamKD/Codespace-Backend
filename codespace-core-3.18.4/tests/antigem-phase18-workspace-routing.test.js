'use strict';
/* Phase 18: workspace/session routing consistency and Android dev-tool terminal delegation. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const client = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const gradle = read('app/build.gradle');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');

test('phase18: workspace identity endpoints are device-owned when Android workspace active', () => {
  assert.match(client, /const CS_DEVICE_WORKSPACE_EP = \/\^\\\/\(codespace\\\/install-location/);
  for (const ep of ['workflow\\/diagnostics', 'tools\\/installed', 'dev\\/', 'ext\\/package\\/inspect']) {
    assert.ok(client.includes(ep), 'missing device-owned endpoint group ' + ep);
  }
  assert.match(client, /csDeviceCap\('localFiles'\) && CS_DEVICE_WORKSPACE_EP\.test\(pathname\)/);
  assert.match(client, /csAndroidWorkspaceActive\(\)/);
  assert.match(client, /return await csNativeCall\(pathname, body, signal\);/);
});

test('phase18: native side implements every newly device-routed endpoint', () => {
  for (const route of ['/codespace/install-location', '/workflow/diagnostics', '/tools/installed',
    '/dev/health', '/dev/diagnostics', '/dev/tests', '/dev/lint', '/dev/deps', '/dev/unused', '/ext/package/inspect']) {
    assert.ok(main.includes('"' + route + '"') || main.includes('"' + route.split('/').slice(0, 2).join('/') + '"'),
      'native route missing for ' + route);
  }
  assert.match(main, /private fun localInstallLocation\(\): JSONObject/);
  assert.match(main, /private fun localWorkflowDiagnostics\(\): JSONObject/);
});

test('phase18: Android dev tools delegate to real /run commands with approval', () => {
  assert.match(bridge, /function p18AndroidLocal\(\)/);
  assert.match(bridge, /async function p18Scripts\(sig\)/);
  assert.match(bridge, /async function p18RunDevCommand\(command, toolName, sig, seconds\)/);
  assert.match(bridge, /bApproved\('\/run', \{ command, timeout: seconds \|\| 300 \}/);
  assert.match(bridge, /approve\('Run ' \+ toolName \+ '\?'/);
  for (const name of ['run_tests', 'get_diagnostics', 'lint_project']) {
    assert.ok(bridge.includes("case '" + name + "': {"), 'missing tool ' + name);
  }
  assert.match(bridge, /No test command is configured in package\.json/);
  assert.match(bridge, /No typecheck\/lint script is configured in package\.json/);
  assert.match(bridge, /No lint script is configured in package\.json/);
});

test('phase18: no fake linter/test success is reported', () => {
  assert.match(bridge, /Nothing was executed/);
  assert.doesNotMatch(bridge, /p18RunDevCommand[\s\S]{0,400}st: 'ok' \}/);
  assert.match(bridge, /exitCode: r\.exitCode/);
});

test('phase18: CLI, permissions and previous phase behavior preserved', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/term/signal', '/dev/phase15-selftest', '/phase12/snapshot/save']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(client, /CS_DEVICE_TERMINAL_EP/);
  assert.match(bridge, /case 'codebase_index_rebuild'/);
  assert.match(bridge, /case 'code_search'/);
});

test('phase18: GPL archive identity updated for repaired routing/delegation sources', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:18|19|20|21|22|23|24|25)-GPL-source\.zip/);
  for (const name of ['03-bridge-client.js', '09-browser-bridge.js', '08-tools.js']) {
    assert.ok(gradle.includes(name), 'GPL archive missing ' + name);
  }
  for (const name of ['IMPLEMENTATION-REPORT', 'TEST-REPORT', 'SECURITY-REPORT']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE18-' + name + '.md'), 'GPL archive missing ' + name);
  }
});
