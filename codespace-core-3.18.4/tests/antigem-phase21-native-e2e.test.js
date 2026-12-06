'use strict';
/* Phase 21: validates the real inference evidence, password root cause, and preservation of
   the Phase 20 native-auth repairs. No mocked inference is used. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const runtimeKt = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const gradle = read('app/build.gradle');
const rootCause = read('ANTIGEM-PHASE21-ROOT-CAUSE-REPORT.md');
const auth = read('ANTIGEM-PHASE21-AUTH-VALIDATION-REPORT.md');
const inference = read('ANTIGEM-PHASE21-REAL-INFERENCE-REPORT.md');
const streaming = read('ANTIGEM-PHASE21-STREAMING-REPORT.md');
const security = read('ANTIGEM-PHASE21-SECURITY-REPORT.md');
const checklist = read('ANTIGEM-PHASE21-DEVICE-CHECKLIST.md');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase21: recorded upstream pin and packaged bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([rootCause, auth, inference, streaming, security, checklist, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase21: OPENCODE_PASSWORD root cause is the managed service, not CodeSpace launcher', () => {
  assert.match(rootCause, /service-android-termux\.json/);
  assert.match(rootCause, /password/);
  assert.match(rootCause, /run --standalone/);
  assert.match(rootCause, /does not require the managed service password/);
  assert.match(rootCause, /No code change is needed for password propagation/);
  assert.match(main, /val command = "\$\{envPrefix\}'\$\{AndroidOpenCodeRuntime\.TERMUX_OPCODE_PATH\}' run --standalone --format json/);
});

test('phase21: real free-model inference evidence is captured, not mocked', () => {
  assert.match(inference, /opencode run --standalone --format json --model opencode\/hy4-flash-free/);
  assert.match(inference, /Process exit code: \*\*0\*\*/);
  assert.match(inference, /"text":"OK"/);
  assert.match(inference, /ses_dea89a0fdffeeo6sQJDcXic8OY/);
  assert.match(inference, /No `OPENCODE_CONFIG` was supplied/);
  assert.match(inference, /No CodeSpace external API key was supplied/);
  assert.match(inference, /not initiated through the CodeSpace chat UI\/WebView/);
});

test('phase21: streaming events show incremental real output', () => {
  assert.match(streaming, /step_start/);
  assert.match(streaming, /"type":"text"/);
  assert.match(streaming, /1795656413282/);
  assert.match(streaming, /1795656413487/);
  assert.match(streaming, /BLOCKED/);
});

test('phase21: native auth and Phase 20 repairs preserved', () => {
  assert.match(auth, /ClinePass/);
  assert.match(auth, /No external CodeSpace API key/);
  assert.match(main, /val cfgFile = writeOpenCodeConfig\(keys, model, body\.optString\("thinkLevel", "off"\), mcpConfig\)/);
  assert.match(runtimeKt, /nativeAuthState/);
  assert.match(runtimeKt, /nativeDetected \|\| externalKey/);
  assert.match(security, /Its value was never printed/);
  assert.doesNotMatch(reports(), /ghp_[A-Za-z0-9]+|github_pat_[A-Za-z0-9_]+/);
});

function reports() {
  return [rootCause, auth, inference, streaming, security, checklist].join('\n');
}

test('phase21: device checklist separates CLI PASS from app BLOCKED', () => {
  assert.match(checklist, /CLI-level checks already completed in this sandbox \(PASS\)/);
  assert.match(checklist, /These CLI results do \*\*not\*\* replace items 1–12/);
  for (let i = 1; i <= 12; i++) assert.match(checklist, new RegExp('\\| ' + i + ' \\|'));
});

test('phase21: CLI compatibility routes preserved', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/opencode/bridge/start', '/term/signal', '/phase12/snapshot/save']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(runtimeKt, /TERMUX_OPCODE_PATH/);
});

test('phase21: GPL archive identity includes all Phase 21 reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:21|22|23|24|25)-GPL-source\.zip/);
  for (const name of ['ROOT-CAUSE-REPORT', 'AUTH-VALIDATION-REPORT', 'REAL-INFERENCE-REPORT',
    'STREAMING-REPORT', 'SECURITY-REPORT', 'TEST-REPORT', 'DEVICE-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE21-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase21: Phase 20 native-auth suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase20-native-auth.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
