'use strict';
/* Phase 14 validation. One test drives the REAL pinned bridge binary on this ARM64 Android
   device; the rest are real source/config audits. CodeSpace UI/PTY interaction remains pending. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawn } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kt = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const ptyKt = read('app/src/main/java/com/codespace/android/NativePty.kt');
const ptyCpp = read('app/src/main/cpp/native-pty.cpp');
const clientJs = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const gradle = read('app/build.gradle');
const deviceChecklist = read('ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md');
const matrix = read('ANTIGEM-PHASE14-CAPABILITY-PARITY-MATRIX.md');

const sleep = ms => new Promise(r => setTimeout(r, ms));

function prop(name) {
  try { return execFileSync('getprop', [name], { encoding: 'utf8' }).trim(); } catch { return ''; }
}
const isAndroidArm64 = prop('ro.product.cpu.abi') === 'arm64-v8a' && Number(prop('ro.build.version.sdk') || 0) >= 26;

async function httpCode(url, headers = {}, method = 'GET') {
  try {
    const r = await fetch(url, { method, headers, signal: AbortSignal.timeout(4000) });
    await r.text();
    return r.status;
  } catch { return 0; }
}

test('phase14: packaged bridge and recorded upstream pin match the Android ARM64 baseline', () => {
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const bytes = fs.readFileSync(bin);
  assert.equal(bytes.subarray(0, 4).toString('hex'), '7f454c46', 'bridge must be an ELF binary');
  assert.equal(bytes[4], 2, 'bridge must be ELF64');
  assert.equal(bytes.readUInt16LE(18), 0xb7, 'bridge must target AArch64');
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([deviceChecklist, matrix, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  if (prop('ro.product.cpu.abi')) assert.equal(prop('ro.product.cpu.abi'), 'arm64-v8a');
  if (prop('ro.build.version.sdk')) assert.ok(Number(prop('ro.build.version.sdk')) >= 26);
});

test('phase14: pinned bridge binary hash is unchanged', () => {
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase14: REAL bridge smoke on this device — loopback, auth, SSE route and graceful shutdown', { skip: !isAndroidArm64 ? 'requires ARM64 Android runtime; ELF/provenance are checked separately' : false }, async () => {
  const src = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const tmp = path.join(root, '..', '..', 'files', 'usr', 'tmp', 'opencode', 'phase14-bridge-smoke');
  fs.mkdirSync(path.join(tmp, 'home'), { recursive: true });
  const bin = path.join(tmp, 'bridge');
  fs.copyFileSync(src, bin);
  fs.chmodSync(bin, 0o700);
  const token = 'p14testtoken';
  const framed = 'x-ag' + token + '_9qx';
  const port = 21000 + Math.floor(Math.random() * 8000);
  const base = 'http://127.0.0.1:' + port;
  const child = spawn(bin, ['--no-hub', '--no-claude', '--no-codex', '--no-opencode', '-t', token, '-p', String(port), '--bind', '127.0.0.1'], {
    cwd: tmp, env: { ...process.env, HOME: path.join(tmp, 'home') }, stdio: ['ignore', 'pipe', 'pipe']
  });
  let log = '';
  child.stdout.on('data', d => { log += d.toString(); });
  child.stderr.on('data', d => { log += d.toString(); });
  try {
    let health = 0;
    for (let i = 0; i < 40 && health !== 200; i++) { await sleep(150); health = await httpCode(base + '/api/health'); }
    assert.equal(health, 200, 'bridge health did not become ready on loopback: ' + log.slice(-1000));
    assert.match(log, /running at http:\/\/127\.0\.0\.1:/, 'bridge must bind only loopback');
    assert.equal(await httpCode(base + '/api/opencode/status'), 401, 'unauthenticated relay must be rejected');
    assert.equal(await httpCode(base + '/api/opencode/status', { [framed]: 'true' }), 503, 'authenticated but disabled OpenCode must report honestly');
    assert.equal(await httpCode(base + '/api/opencode/x/event'), 401, 'unauthenticated SSE route must be rejected');
    assert.equal(await httpCode(base + '/api/opencode/x/event', { [framed]: 'true', Accept: 'text/event-stream' }), 503, 'SSE relay route must exist with upstream envelope behavior');
    assert.equal(await httpCode(base + '/api/shutdown', { [framed]: 'true' }, 'POST'), 200, 'graceful shutdown must work');
    let stopped = false;
    for (let i = 0; i < 30; i++) { await sleep(100); if (await httpCode(base + '/api/health') === 0) { stopped = true; break; } }
    assert.equal(stopped, true, 'bridge port remained open after shutdown');
    assert.match(log, /server stopped/);
  } finally {
    if (child.exitCode === null) child.kill('SIGKILL');
  }
});

test('phase14: headless reliability routes exist and reuse existing APIs', () => {
  for (const route of ['/term/reconcile', '/workflow/status', '/perm/get', '/audit/list', '/term/signal', '/term/info']) {
    assert.ok(kt.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(kt, /private fun phase14ReconcileTerminals\(\): JSONObject/);
  assert.match(kt, /private fun localWorkflowStatus\(\): JSONObject/);
  assert.match(kt, /private fun localPermissionGet\(\): JSONObject/);
  assert.match(kt, /private fun localAuditList\(body: JSONObject\): JSONObject/);
  assert.match(kt, /Thread \{ runCatching \{ phase14ReconcileTerminals\(\) \} \}/);
});

test('phase14: approval audit is redacted and records every decision path', () => {
  assert.match(kt, /phase14RecordApproval\(action, "DENIED_MAIN_THREAD"\)/);
  assert.match(kt, /phase14RecordApproval\(action, "AUTO_ALLOW_ALL"\)/);
  assert.match(kt, /phase14RecordApproval\(action, "AUTO_ALLOW_ROUTINE"\)/);
  assert.match(kt, /phase14RecordApproval\(action, if \(result\) "ALLOWED_BY_USER" else "DENIED_OR_TIMEOUT"\)/);
  assert.match(kt, /JSONObject\(\)\.put\("at".*\)\.put\("action", action\.take\(120\)\)/);
  assert.doesNotMatch(kt, /phase14RecordApproval[\s\S]{0,700}put\("path"/);
  assert.match(kt, /while \(all\.length\(\) > 200\) all\.remove\(0\)/);
});

test('phase14: stale-process recovery matches /proc/cwd and cmdline before signalling', () => {
  assert.match(kt, /File\("\/proc\/\$pid"\)/);
  assert.match(kt, /File\(proc, "cwd"\)\.canonicalPath/);
  assert.match(kt, /File\(proc, "cmdline"\)\.readBytes\(\)/);
  assert.match(kt, /cwd == rec\.optString\("cwd", ""\) && cmd\.contains\(shell\)/);
  assert.match(kt, /NativePty\.stopProcessGroup\(pid\)/);
  assert.match(kt, /phase14TerminalFile\.delete\(\)/);
  assert.match(kt, /PTY file descriptors cannot survive app process death/);
  assert.match(kt, /phase14TerminalRemember\(session\)/);
  assert.match(kt, /phase14TerminalForget\(id\)/);
});

test('phase14: workflow status is honest real terminal state', () => {
  assert.match(kt, /localTerminalList\(\)\.optJSONArray\("terminals"\)/);
  assert.match(kt, /\.put\("running", running\)/);
  assert.match(kt, /\.put\("status", if \(running\) "running" else "stopped"\)/);
  assert.match(kt, /no simulated workflow stages or dev-server URLs/);
  assert.match(clientJs, /workflow\\\/status/);
});

test('phase14: device-owned routing includes new headless terminal routes', () => {
  assert.match(clientJs, /term\\\/\(start\|read\|write\|resize\|stop\|close\|kill\|signal\|cancel\|info\|list\|reconcile\)/);
  assert.match(clientJs, /workflow\\\/status\|perm\\\/get\|audit\\\/list/);
});

test('phase14: Phase 13 terminal reliability and secret protection are preserved', () => {
  assert.match(ptyKt, /startWithEnv/);
  assert.match(ptyKt, /external fun signal/);
  assert.doesNotMatch(ptyCpp, /extern char\*\* environ/);
  assert.match(kt, /Sensitive environment variables are not allowed/);
  assert.match(kt, /NativePty\.signal\(session\.ptyFd, session\.ptyPid, signal\)/);
  assert.match(ptyCpp, /128 \+ WTERMSIG\(status\)/);
});

test('phase14: CLI compatibility routes are unchanged', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe']) {
    assert.ok(kt.includes('"' + route + '"'), 'missing CLI route ' + route);
  }
  assert.match(kt, /"\/phase12\/snapshot\/save"/);
  assert.match(kt, /"\/term\/start"/);
});

test('phase14: parity matrix and device report do not claim unverified UI tests', () => {
  assert.match(matrix, /PENDING/);
  assert.match(matrix, /Partially implemented/);
  assert.match(matrix, /Not applicable on Android/);
  assert.match(deviceChecklist, /could not install|unavailable|not able/i);
  assert.match(deviceChecklist, /bridge/);
});

test('phase14: GPL archive includes all Phase 14 modifications and reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:14|15|16|17|18|19|20|21|22|23|24|25|25)-GPL-source\.zip/);
  for (const name of ['03-bridge-client.js', 'MainActivity.kt', 'NativePty.kt', 'native-pty.cpp', '17-terminal.js']) {
    assert.ok(gradle.includes(name), 'GPL archive missing ' + name);
  }
  for (const name of ['DEVICE-TEST-REPORT', 'CAPABILITY-PARITY-MATRIX', 'IMPLEMENTATION-REPORT', 'SECURITY-REPORT', 'TEST-REPORT']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE14-' + name + '.md'), 'GPL archive missing ' + name);
  }
});
