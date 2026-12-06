'use strict';
/* Phase 16: real bridge smoke on this ARM64 device plus strict acceptance-report honesty.
   App-level UI/model tests are NEVER inferred from static audits or HTTP 200 alone. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawn, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const gradle = read('app/build.gradle');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const acceptance = read('ANTIGEM-PHASE16-DEVICE-ACCEPTANCE-REPORT.md');
const checklist = read('ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md');
const issues = read('ANTIGEM-PHASE16-REMAINING-ISSUES.md');
const security = read('ANTIGEM-PHASE16-SECURITY-REPORT.md');
const sleep = ms => new Promise(r => setTimeout(r, ms));
function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }
function prop(name) { try { return execFileSync('getprop', [name], { encoding: 'utf8' }).trim(); } catch { return ''; } }
const isAndroidArm64 = prop('ro.product.cpu.abi') === 'arm64-v8a' && Number(prop('ro.build.version.sdk') || 0) >= 26;

test('phase16: bridge hash, AArch64 ELF and pinned upstream provenance are unchanged', () => {
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const bytes = fs.readFileSync(bin);
  assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'), '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
  assert.equal(bytes.subarray(0, 4).toString('hex'), '7f454c46');
  assert.equal(bytes[4], 2);
  assert.equal(bytes.readUInt16LE(18), 0xb7);
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([acceptance, checklist, issues, security, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  if (prop('ro.product.cpu.abi')) assert.equal(prop('ro.product.cpu.abi'), 'arm64-v8a');
});

test('phase16: REAL bridge smoke on this device (free loopback port)', { skip: !isAndroidArm64 ? 'requires ARM64 Android runtime; ELF/provenance are checked separately' : false }, async () => {
  const src = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const base = path.join(root, '..', '..', 'files', 'usr', 'tmp', 'opencode', 'phase16-suite-bridge');
  fs.rmSync(base, { recursive: true, force: true });
  fs.mkdirSync(path.join(base, 'home'), { recursive: true });
  const bin = path.join(base, 'bridge');
  fs.copyFileSync(src, bin);
  fs.chmodSync(bin, 0o700);
  const token = 'p16suitetokn';
  const framed = 'x-ag' + token + '_9qx';
  const port = 22000 + Math.floor(Math.random() * 8000);
  const url = 'http://127.0.0.1:' + port;
  const child = spawn(bin, ['--no-hub', '--no-claude', '--no-codex', '--no-opencode', '-t', token, '-p', String(port), '--bind', '127.0.0.1'], {
    cwd: base, env: { ...process.env, HOME: path.join(base, 'home') }, stdio: ['ignore', 'pipe', 'pipe']
  });
  let log = '';
  child.stdout.on('data', d => log += d.toString());
  child.stderr.on('data', d => log += d.toString());
  const code = async (p, opts = {}) => {
    try { const r = await fetch(url + p, { ...opts, signal: AbortSignal.timeout(4000) }); await r.text(); return r.status; }
    catch { return 0; }
  };
  try {
    let health = 0;
    for (let i = 0; i < 60 && health !== 200; i++) { await sleep(200); health = await code('/api/health'); }
    assert.equal(health, 200, 'health failed: ' + log.slice(-800));
    assert.match(log, new RegExp('running at http://127\\.0\\.0\\.1:' + port));
    assert.equal(await code('/api/opencode/status'), 401);
    assert.equal(await code('/api/opencode/status', { headers: { [framed]: 'true' } }), 503);
    assert.equal(await code('/api/opencode/x/event'), 401);
    assert.equal(await code('/api/opencode/x/event', { headers: { [framed]: 'true', Accept: 'text/event-stream' } }), 503);
    assert.equal(await code('/api/shutdown', { method: 'POST', headers: { [framed]: 'true' } }), 200);
    let after = 0;
    for (let i = 0; i < 30; i++) { await sleep(100); after = await code('/api/health'); if (after === 0) break; }
    assert.equal(after, 0, 'port remained open after shutdown');
    assert.match(log, /antiGem Go server stopped/);
  } finally { if (child.exitCode === null) child.kill('SIGKILL'); }
});

test('phase16: acceptance report classifies every workflow honestly', () => {
  assert.match(acceptance, /\| PASS \| 3 \|/);
  assert.match(acceptance, /\| FAIL \| 0 \|/);
  assert.match(acceptance, /\| BLOCKED \| 12 \|/);
  assert.match(acceptance, /\| NOT TESTED \| 6 \|/);
  assert.match(acceptance, /BLOCKED and NOT TESTED are never counted as PASS/);
  assert.match(acceptance, /EADDRINUSE/);
  assert.match(acceptance, /127\.0\.0\.1:18764/);
  assert.doesNotMatch(acceptance, /app-mediated bridge on the required port[^\n]*PASS/i);
});

test('phase16: manual checklist and issues list cover all blocked workflows', () => {
  for (const phrase of ['18764', 'health', 'provider/key', 'CTRL+C', 'SIGKILL', 'SSE reconnects',
    'SAF folder', 'approval dialog', 'logcat', 'restart']) {
    assert.ok(checklist.toLowerCase().includes(phrase.toLowerCase()), 'checklist missing ' + phrase);
  }
  assert.match(issues, /pm install/);
  assert.match(issues, /INJECT_EVENTS/);
  assert.match(issues, /EADDRINUSE/);
  assert.match(issues, /None\. No reproducible product defect/);
  assert.match(security, /No SELinux bypass was attempted/);
});

test('phase16: GPL archive identity and release metadata updated', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:16|17|18|19|20|21|22|23|24|25|25)-GPL-source\.zip/);
  for (const name of ['DEVICE-ACCEPTANCE-REPORT', 'TEST-REPORT', 'SECURITY-REPORT',
    'CAPABILITY-PARITY-MATRIX', 'REMAINING-ISSUES', 'MANUAL-TEST-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE16-' + name + '.md'), 'GPL archive missing ' + name);
  }
  assert.match(gradle, /versionName '3\.19\.1-android-v51\.17'/);
  assert.match(gradle, /1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014/);
});

test('phase16: CLI, permissions and Phase 12/13/14/15 routes preserved', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/term/signal', '/term/info', '/term/reconcile', '/dev/phase15-selftest', '/phase12/snapshot/save']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(main, /BuildConfig\.DEBUG/);
  assert.match(main, /Sensitive environment variables are not allowed/);
  assert.match(main, /phase14RecordApproval\(action/);
});

test('phase16: Phase 15 app-integration suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase15-app-integration.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
