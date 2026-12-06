'use strict';
/* Phase 19: validates the 18764 diagnostic evidence, honest acceptance classification,
   and persistence of Phase 18 routing/dev-tool repairs. No app UI is claimed. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const client = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const gradle = read('app/build.gradle');
const portDiag = read('ANTIGEM-PHASE19-PORT-18764-DIAGNOSTIC.md');
const deviceReport = read('ANTIGEM-PHASE19-DEVICE-TEST-REPORT.md');
const identity = read('ANTIGEM-PHASE19-RUNTIME-IDENTITY-REPORT.md');
const devTools = read('ANTIGEM-PHASE19-DEV-TOOLS-TEST-REPORT.md');
const security = read('ANTIGEM-PHASE19-SECURITY-REPORT.md');
const remaining = read('ANTIGEM-PHASE19-REMAINING-ISSUES.md');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase19: upstream pin and bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([portDiag, deviceReport, identity, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase19: port 18764 diagnostic records real device PASS evidence', () => {
  for (const line of ['health=200', 'status_unauth=401', 'status_auth=503', 'sse_unauth=401',
    'sse_auth=503', 'shutdown=200', 'health_after=0', 'loopback_log=true', 'stopped_log=true']) {
    assert.ok(portDiag.includes(line), 'missing port evidence ' + line);
  }
  assert.match(portDiag, /BIND FREE/);
  assert.match(portDiag, /EADDRINUSE/);
  assert.match(portDiag, /another UID\/process/);
  assert.match(portDiag, /No product defect was found/);
});

test('phase19: acceptance report never converts blocked work into PASS', () => {
  assert.match(deviceReport, /\| PASS \| 6 \|/);
  assert.match(deviceReport, /\| FAIL \| 0 \|/);
  assert.match(deviceReport, /\| BLOCKED \| 13 \|/);
  assert.match(deviceReport, /\| NOT TESTED \| 6 \|/);
  assert.match(deviceReport, /BLOCKED and NOT TESTED are never counted as PASS/);
  assert.match(deviceReport, /not fully device-validated/);
  assert.match(remaining, /None\. The `18764` blocker was transient/);
});

test('phase19: runtime identity and dev-tool reports are honest about sandbox limits', () => {
  assert.match(identity, /BLOCKED/);
  assert.match(identity, /\/opt\/render\/project\/src/);
  assert.match(identity, /\/usr\/bin\/node/);
  assert.match(devTools, /BLOCKED/);
  assert.match(devTools, /no lint\/typecheck script/);
  assert.match(devTools, /Nothing was executed/);
  assert.match(security, /No credential, API key or provider token was exposed/);
});

test('phase19: Phase 18 routing and dev-tool delegation fixes remain present', () => {
  assert.match(client, /const CS_DEVICE_WORKSPACE_EP = \/\^\\\/\(codespace\\\/install-location/);
  assert.match(client, /csDeviceCap\('localFiles'\) && CS_DEVICE_WORKSPACE_EP\.test\(pathname\)/);
  assert.match(bridge, /function p18AndroidLocal\(\)/);
  assert.match(bridge, /async function p18Scripts\(sig\)/);
  assert.match(bridge, /async function p18RunDevCommand\(command, toolName, sig, seconds\)/);
  assert.match(bridge, /bApproved\('\/run', \{ command, timeout: seconds \|\| 300 \}/);
  for (const name of ['run_tests', 'get_diagnostics', 'lint_project']) {
    assert.ok(bridge.includes("case '" + name + "': {"), 'missing tool ' + name);
  }
});

test('phase19: GPL archive identity and all Phase 19 reports included', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:19|20|21|22|23|24|25|25)-GPL-source\.zip/);
  for (const name of ['DEVICE-TEST-REPORT', 'PORT-18764-DIAGNOSTIC', 'RUNTIME-IDENTITY-REPORT',
    'DEV-TOOLS-TEST-REPORT', 'SECURITY-REPORT', 'MANUAL-ACCEPTANCE-RESULTS', 'REMAINING-ISSUES', 'TEST-REPORT']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE19-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase19: Phase 18 regression suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase18-workspace-routing.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 6/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 6/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
