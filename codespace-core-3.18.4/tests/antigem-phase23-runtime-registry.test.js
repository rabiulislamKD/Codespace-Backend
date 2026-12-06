'use strict';
/* Phase 23: shared runtime capability registry and execution-path regression tests. */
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
const nodeSvc = read('app/src/main/java/com/codespace/android/NodeRuntimeService.kt');
const client = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const composer = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const gradle = read('app/build.gradle');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase23: recorded upstream pin and packaged bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  const provenance = read('ANTIGEM-PHASE23-ARCHITECTURE-AUDIT.md');
  assert.ok([provenance, read('ANTIGEM-PHASE23-TEST-REPORT.md'), read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase23: shared capability registry is wired to real checks', () => {
  assert.match(main, /"\/runtime\/capabilities" -> localRuntimeCapabilities\(\)/);
  assert.match(main, /"\/process\/status" -> localProcessStatus\(\)/);
  assert.match(main, /private fun localRuntimeCapabilities\(\): JSONObject/);
  assert.match(main, /private fun nativePtyAvailable\(\): Boolean/);
  assert.match(main, /NativePty\.resize\(-1, 80, 24\)/);
  for (const name of ['termux_shell', 'nodejs_mobile', 'chaquopy_python', 'jgit', 'npm',
    'pypi_installer', 'opencode_cli', 'native_pty']) {
    assert.ok(main.includes('row("' + name + '"'), 'missing runtime row ' + name);
  }
  for (const label of ['AVAILABLE', 'PARTIAL', 'BLOCKED']) assert.ok(main.includes('"' + label + '"'));
});

test('phase23: Node cwd gate accepts configured device-storage workspace', () => {
  assert.match(nodeSvc, /getSharedPreferences\("codespace", MODE_PRIVATE\)\.getString\("workspace_dir", ""\)/);
  assert.match(nodeSvc, /roots\.any \{ root -> cwd\.path == root\.path \|\| cwd\.path\.startsWith\(root\.path \+ File\.separator\) \}/);
  assert.match(main, /supportsNpmRegistryInstall/);
});

test('phase23: agent can inspect and select existing runtimes through existing routes', () => {
  for (const name of ['runtime_capabilities', 'node_exec', 'python_exec', 'git_status', 'git_diff']) {
    assert.ok(tools.includes("name: '" + name + "'"), 'missing tool ' + name);
  }
  assert.match(bridge, /case 'runtime_capabilities'/);
  assert.match(bridge, /case 'node_exec'/);
  assert.match(bridge, /case 'python_exec'/);
  assert.match(bridge, /case 'git_status'/);
  assert.match(bridge, /case 'git_diff'/);
  assert.match(bridge, /\/runtime\/node\/exec/);
  assert.match(bridge, /\/runtime\/python\/exec/);
  assert.ok(client.includes('runtime\\/(capabilities|status|native-pty\\/build|node\\/(exec|run|status)|python\\/(exec|run))'));
  assert.ok(client.includes('process\\/status'));
});

test('phase23: dynamic runtime reporting replaces hardcoded [object Object]', () => {
  assert.match(tools, /runtimeVersion\(v, fallback\)/);
  assert.doesNotMatch(tools, /'Node ' \+ i\.node/);
  assert.match(bridge, /toolInstallLimitations/);
  assert.match(bridge, /workspaceKind/);
});

test('phase23: real engine and diagnostic text are preserved in chat results', () => {
  assert.match(composer, /const reported = String\(result\.text \|\| ''\)\.trim\(\)/);
  assert.match(composer, /engine: result\.engine \|\| 'opencode-cli'/);
  assert.match(composer, /model: result\.model \|\| 'OpenCode CLI'/);
});

test('phase23: CLI compatibility and Phase 21 native-auth path preserved', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/term/signal', '/phase12/snapshot/save', '/dev/phase15-selftest']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(main, /run --standalone --format json/);
  assert.match(read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt'), /nativeAuthState/);
});

test('phase23: GPL archive identity includes Phase 23 reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:23|24|25)-GPL-source\.zip/);
  for (const name of ['ARCHITECTURE-AUDIT', 'RUNTIME-MATRIX', 'EXECUTION-REPORT', 'FILESYSTEM-REPORT',
    'PROCESS-REPORT', 'SECURITY-REPORT', 'APP-VALIDATION-REPORT', 'TEST-REPORT', 'DEVICE-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE23-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase23: Phase 22 audit suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase22-linux-audit.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 7/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 7/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
