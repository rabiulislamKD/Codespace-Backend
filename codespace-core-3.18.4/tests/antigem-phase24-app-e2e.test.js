'use strict';
/* Phase 24: app-level workflow source checks. Device/UI execution remains BLOCKED here. */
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
const ws = read('app/src/main/java/com/codespace/android/AndroidOpenCodeWorkspace.kt');
const composer = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const approvals = read('codespace-core-3.18.4/src-js/07-meters-approvals.js');
const gradle = read('app/build.gradle');
const appAudit = read('ANTIGEM-PHASE24-APP-AUDIT.md');
const deviceRecord = read('ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md');
const perm = read('ANTIGEM-PHASE24-PERMISSION-REPORT.md');
const saf = read('ANTIGEM-PHASE24-SAF-REPORT.md');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase24: upstream pin and bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([appAudit, deviceRecord, perm, saf, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase24: routine auto-allow no longer covers sensitive actions', () => {
  assert.match(main, /val routine = action in setOf\("Write file", "Write text file", "Write binary file", "Create file", "Create folder"\)/);
  assert.doesNotMatch(main, /listOf\("Write ", "Create ", "Move ", "Rename ", "Read "\)/);
  assert.match(perm, /Create Git commit/);
  assert.match(perm, /AUTO_ALLOW_ROUTINE/);
});

test('phase24: self-test cannot pass when secret rejection fails', () => {
  assert.match(main, /if \(!rejected\) throw IllegalStateException\("Sensitive API_KEY was not rejected"\)/);
});

test('phase24: stale reconciliation preserves failed records', () => {
  assert.match(main, /val remaining = org\.json\.JSONArray\(\)/);
  assert.match(main, /else \{ errors\.put\("pid=\$pid stopResult=\$rc"\); remaining\.put\(rec\) \}/);
  assert.match(main, /if \(remaining\.length\(\) == 0\) runCatching \{ phase14TerminalFile\.delete\(\) \}/);
  assert.match(main, /\.put\("ok", errors\.length\(\) == 0\)/);
});

test('phase24: queued messages preserve originating session', () => {
  assert.match(composer, /sessionId: curId/);
  assert.match(approvals, /next\.sessionId && next\.sessionId !== curId && sessions\.some\(s => s\.id === next\.sessionId\)/);
  assert.match(approvals, /curId = next\.sessionId; saveSessionsLocal\(\)/);
});

test('phase24: OpenCode user turn is persisted immediately', () => {
  assert.match(composer, /appendItem\(h\[h\.length - 1\], true\)[\s\S]{0,160}persistSession\(\);/);
});

test('phase24: SAF tree wins over stale device dir in CLI workspace resolution', () => {
  assert.match(ws, /if \(!treeUri\.isNullOrBlank\(\)\) \{/);
  assert.match(ws, /Phase 24: the UI treats a persisted SAF tree as authoritative/);
  assert.match(saf, /workspace split-brain/i);
});

test('phase24: chat execution trace and app blockers documented', () => {
  assert.match(appAudit, /Send → response trace/);
  assert.match(appAudit, /runOpenCodeAndroidLocal/);
  assert.match(appAudit, /BLOCKED/);
  assert.match(deviceRecord, /PASS/);
  assert.match(deviceRecord, /BLOCKED/);
  assert.match(deviceRecord, /NOT TESTED/);
  assert.match(deviceRecord, /Infinix X6881/);
});

test('phase24: GPL archive identity includes all Phase 24 reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:24|25|25)-GPL-source\.zip/);
  for (const name of ['APP-AUDIT', 'CHAT-EXECUTION-REPORT', 'PERMISSION-REPORT', 'STREAMING-REPORT',
    'CANCELLATION-REPORT', 'SESSION-ISOLATION-REPORT', 'SAF-REPORT', 'RESTART-RECOVERY-REPORT',
    'DEVICE-TEST-RECORD', 'TEST-REPORT']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE24-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase24: Phase 23 regression suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase23-runtime-registry.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
