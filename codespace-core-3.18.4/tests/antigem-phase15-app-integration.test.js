'use strict';
/* Phase 15 validation: real source/config audits plus a real child run of the Phase 14
   device-validation suite. App UI interaction is explicitly not claimed. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kt = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const gradle = read('app/build.gradle');
const deviceReport = read('ANTIGEM-PHASE15-DEVICE-TEST-REPORT.md');
const integration = read('ANTIGEM-PHASE15-APP-INTEGRATION-REPORT.md');
const checklist = read('ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md');
const matrix = read('ANTIGEM-PHASE15-CAPABILITY-PARITY-MATRIX.md');

function cleanEnv() {
  const env = { ...process.env };
  delete env.NODE_TEST_CONTEXT;
  delete env.NODE_TEST_REPORTER;
  return env;
}

test('phase15: recorded upstream pin and packaged bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([deviceReport, integration, matrix, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase15: device report records exact install and UI limitations', () => {
  assert.match(deviceReport, /arm64-v8a/);
  assert.match(deviceReport, /pm path com\.codespace\.android/);
  assert.match(deviceReport, /INJECT_EVENTS/);
  assert.match(deviceReport, /uiautomator/);
  assert.match(deviceReport, /install-create -r -i com\.tom\.rv2ide/);
  assert.match(deviceReport, /Reverse mode only supported from shell or system/);
  assert.match(deviceReport, /cannot install a replacement APK/);
});

test('phase15: debug-only self-test route is wired to real app code', () => {
  assert.match(kt, /"\/dev\/phase15-selftest" -> localPhase15SelfTest\(\)/);
  assert.ok(kt.includes('"/dev/phase15-selftest", "/ext/package/inspect" -> localDevEndpoint(pathname, body)'));
  assert.match(kt, /private fun localPhase15SelfTest\(\): JSONObject/);
  assert.match(kt, /require\(BuildConfig\.DEBUG\)/);
  for (const name of ['secret_env_rejected', 'permission_state', 'workflow_status', 'audit_list',
    'terminal_real_operations', 'multiple_sessions', 'background_cancellation', 'stale_process_reconciliation']) {
    assert.ok(kt.includes('step("' + name + '"'), 'missing self-test step ' + name);
  }
});

test('phase15: self-test uses real terminal functions, not mocks', () => {
  for (const call of ['localTerminalStart(', 'localTerminalWrite(', 'localTerminalRead(', 'localTerminalResize(',
    'localTerminalInfo(', 'localTerminalStop(', 'localTerminalRun(', 'localTerminalSignal(',
    'terminalEnvEntries(', 'phase14ReconcileTerminals()']) {
    assert.ok(kt.includes(call), 'self-test must call ' + call);
  }
  assert.match(kt, /echo P15_OK/);
  assert.match(kt, /sleep 8/);
  assert.match(kt, /"SIGINT"/);
});

test('phase15: self-test never silently changes permission mode', () => {
  assert.match(kt, /val auto = \(prefs\.getString\("uwb_perm_mode", "smart"\) \?: "smart"\) == "all"/);
  assert.match(kt, /if \(!auto\) \{[\s\S]{0,500}"skipped", true/);
  assert.match(kt, /approval dialog is required before terminal\/command operations/);
  assert.doesNotMatch(kt, /localPhase15SelfTest[\s\S]{0,3000}putString\("uwb_perm_mode"/);
});

test('phase15: manual acceptance procedure covers all app-level gaps', () => {
  for (const phrase of ['adb install -r', 'am start -n com.codespace.android/.MainActivity',
    '/dev/phase15-selftest', 'CTRL+C', 'SIGTERM and SIGKILL', 'OpenCode session created',
    'permission dialog appears', 'SSE reconnects', 'SAF workspace', 'no API key']) {
    assert.ok(checklist.toLowerCase().includes(phrase.toLowerCase()), 'checklist missing ' + phrase);
  }
  assert.match(checklist, /Do not mark a skipped item as passed/);
});

test('phase15: parity matrix and integration report do not claim app interaction', () => {
  assert.match(matrix, /PENDING DEVICE/);
  assert.match(matrix, /Blocked/);
  assert.match(matrix, /Mocked upstream/);
  assert.match(integration, /full app-level validation is not claimed/i);
});

test('phase15: GPL archive includes all Phase 15 reports and modified sources', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:15|16|17|18|19|20|21|22|23|24|25|25)-GPL-source\.zip/);
  for (const name of ['MainActivity.kt', 'NativePty.kt', 'native-pty.cpp', '03-bridge-client.js', '17-terminal.js']) {
    assert.ok(gradle.includes(name), 'GPL archive missing ' + name);
  }
  for (const name of ['APP-INTEGRATION-REPORT', 'DEVICE-TEST-REPORT', 'CAPABILITY-PARITY-MATRIX',
    'SECURITY-REPORT', 'TEST-REPORT', 'MANUAL-ACCEPTANCE-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE15-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase15: Phase 14 device-validation suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase14-device-validation.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 12/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 11/);
  assert.match(r.stdout + r.stderr, /[#ℹ] skipped 1/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
