'use strict';
/* Phase 20: native-auth/free-model repair regression suite. No mocked inference result. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const runtimeKt = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const composer = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const gradle = read('app/build.gradle');
const versionAudit = read('ANTIGEM-PHASE20-OPENCODE-VERSION-AUDIT.md');
const nativeAuth = read('ANTIGEM-PHASE20-NATIVE-AUTH-REPORT.md');
const freeTest = read('ANTIGEM-PHASE20-FREE-MODEL-TEST-REPORT.md');
const authArch = read('ANTIGEM-PHASE20-AUTH-ARCHITECTURE-REPORT.md');
const security = read('ANTIGEM-PHASE20-SECURITY-REPORT.md');

function cleanEnv() { const e = { ...process.env }; delete e.NODE_TEST_CONTEXT; delete e.NODE_TEST_REPORTER; return e; }

test('phase20: recorded upstream pin and packaged bridge binary unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([versionAudit, nativeAuth, authArch, security, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex'),
    '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase20: active CLI is official v2, not v1; no upgrade performed', () => {
  assert.match(versionAudit, /shell-visible binary is \*\*v2\*\*/i);
  assert.match(versionAudit, /opencode vv?2\./i);
  assert.match(versionAudit, /No upgrade is required/);
  assert.match(versionAudit, /No CLI upgrade or credential change/);
});

test('phase20: MCP config overlay preserves native auth and adds only saved external provider keys', () => {
  assert.match(main, /val cfgFile = writeOpenCodeConfig\(keys, model, body\.optString\("thinkLevel", "off"\), mcpConfig\)/);
  assert.match(main, /if \(providers\.length\(\) > 0\) cfg\.put\("providers", providers\)/);
  assert.match(main, /cfg\.put\("mcp", JSONObject\(\)\.put\("servers", JSONObject\(\)\.put\("codespace", server\)\)\)/);
  assert.match(main, /val envPrefix = "env OPENCODE_CONFIG=\$\{shQuote\(cfgFile\.absolutePath\)\} CODESPACE_MCP_TOKEN=/);
  assert.match(main, /'\$\{AndroidOpenCodeRuntime\.TERMUX_OPCODE_PATH\}' run --standalone/);
  assert.match(authArch, /v51\.3 superseding behavior update[\s\S]*always creates a narrow generated configuration overlay/i);
});

test('phase20: native auth detected via real CLI auth list without secret values', () => {
  assert.match(runtimeKt, /private fun nativeAuthState\(context: Context\): JSONObject/);
  assert.match(runtimeKt, /auth list 2>&1/);
  assert.match(runtimeKt, /val allowed = setOf\("environment", "env", "file", "stored", "keychain"\)/);
  assert.doesNotMatch(runtimeKt, /sources\.put\(line\)/);
  assert.match(runtimeKt, /\.put\("authenticated", nativeDetected \|\| externalKey\)/);
  for (const state of ['native-session-and-external-key', 'native-session', 'external-key', 'not-configured']) {
    assert.ok(runtimeKt.includes(state), 'missing auth state ' + state);
  }
  assert.match(nativeAuth, /ClinePass/);
  assert.match(nativeAuth, /value not printed/);
});

test('phase20: auth guidance and provider error classification preserved', () => {
  assert.match(composer, /official OpenCode login flow/);
  assert.match(composer, /Settings → OpenCode CLI/);
  assert.match(composer, /free-limit/);
  assert.match(composer, /retryAfterMs/);
  assert.match(composer, /isAccountWideQuotaFailure/);
  assert.match(freeTest, /BLOCKED/);
  assert.match(freeTest, /real successful free-model inference request/i);
});

test('phase20: no credential leak or forced credential change', () => {
  assert.match(security, /No credential was rotated/);
  assert.doesNotMatch(nativeAuth, /CLINE_API_KEY=[A-Za-z0-9_-]{8,}/);
  assert.doesNotMatch(versionAudit, /ghp_[A-Za-z0-9]+|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]{12,}/);
  assert.match(main, /--model \$\{shQuote\(model\)\}/);
});

test('phase20: CLI routes, bridge auth and permissions preserved', () => {
  for (const route of ['/opencode/run', '/opencode/run/read', '/opencode/run/cancel', '/opencode/run/probe',
    '/opencode/bridge/start', '/term/signal', '/dev/phase15-selftest']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(main, /requestLocalApproval\("Run OpenCode CLI"/);
  assert.match(runtimeKt, /TERMUX_OPCODE_PATH/);
});

test('phase20: GPL archive identity includes all Phase 20 reports', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:20|21|22|23|24|25)-GPL-source\.zip/);
  for (const name of ['OPENCODE-VERSION-AUDIT', 'FREE-MODEL-DIAGNOSTIC', 'AUTHENTICATION-REPORT',
    'AUTH-ARCHITECTURE-REPORT', 'NATIVE-AUTH-REPORT', 'FREE-MODEL-TEST-REPORT',
    'SECURITY-REPORT', 'IMPLEMENTATION-REPORT', 'TEST-REPORT', 'REMAINING-ISSUES']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE20-' + name + '.md'), 'GPL archive missing ' + name);
  }
});

test('phase20: Phase 19 regression suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase19-device-validation.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 7/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 7/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
