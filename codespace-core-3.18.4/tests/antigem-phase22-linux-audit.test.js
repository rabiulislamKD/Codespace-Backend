'use strict';
/* Phase 22: source-audit regression tests. No runtime download/install is exercised. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const audit = read('ANTIGEM-PHASE22-LINUX-AUDIT.md');
const matrix = read('ANTIGEM-PHASE22-CAPABILITY-MATRIX.md');
const decision = read('ANTIGEM-PHASE22-ARCHITECTURE-DECISION.md');
const install = read('ANTIGEM-PHASE22-INSTALLATION-REPORT.md');
const security = read('ANTIGEM-PHASE22-SECURITY-REPORT.md');
const checklist = read('ANTIGEM-PHASE22-DEVICE-CHECKLIST.md');
const gradle = read('app/build.gradle');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const runtimeKt = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase22: preserved upstream pin and source audit identify the 400 MB artifact', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([audit, matrix, decision, install, security, checklist].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  assert.match(audit, /rootfs-v2/);
  assert.match(audit, /bootrapz_2026-11-19\.zip/);
  assert.match(audit, /400,054,861 bytes/);
  assert.match(audit, /releases\/download\/rootfs-v2/);
  assert.match(audit, /No SHA-256, MD5 or signature/);
});

test('phase22: no rootfs download or install was performed', () => {
  assert.match(install, /no Linux environment was downloaded, extracted or installed/);
  assert.match(install, /NOT APPLICABLE/);
  assert.match(checklist, /NOT APPLICABLE/);
  assert.match(security, /No external rootfs was downloaded, extracted or executed/);
});

test('phase22: capability matrix is honest about Termux vs full Linux userspace', () => {
  for (const label of ['PASS', 'PARTIAL', 'FAIL (upstream)', 'BLOCKED (upstream)', 'NOT APPLICABLE']) {
    assert.ok(matrix.includes(label), 'missing status ' + label);
  }
  assert.match(matrix, /No separate rootfs/);
  assert.match(matrix, /do not adopt weaker extraction model/i);
  assert.match(matrix, /real free-model inference proven in Phase 21/);
});

test('phase22: architecture decision keeps Termux primary and rejects rootfs integration', () => {
  assert.match(decision, /Option A/);
  assert.match(decision, /do not integrate the AntiGem rootfs/i);
  assert.match(decision, /duplicates capabilities/);
  assert.match(decision, /No new UI, no new engine/);
  assert.match(decision, /no replacement APK is published/);
});

test('phase22: existing CodeSpace capabilities and OpenCode path untouched', () => {
  assert.match(main, /TERMUX_OPCODE_PATH/);
  assert.match(runtimeKt, /TERMUX_OPCODE_PATH/);
  assert.match(runtimeKt, /nativeAuthState/);
  assert.match(main, /safeFile\(relative: String\)/);
  assert.match(main, /requestLocalApproval\("Run OpenCode CLI"/);
});

test('phase22: GPL archive identity includes all Phase 22 reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:22|23|24|25)-GPL-source\.zip/);
  for (const name of ['LINUX-AUDIT', 'CAPABILITY-MATRIX', 'ARCHITECTURE-DECISION',
    'INSTALLATION-REPORT', 'SECURITY-REPORT', 'TEST-REPORT', 'DEVICE-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE22-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase22: Phase 21 native-auth suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase21-native-e2e.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 9/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
