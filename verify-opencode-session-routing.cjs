'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert/strict');

(async () => {
  const file = path.join(__dirname, 'codespace-core-3.18.4/src-js/19-activitybar-composer.js');
  const source = fs.readFileSync(file, 'utf8');
  const androidAssetFile = path.join(__dirname, 'app/src/main/assets/codespace-web/js/19-activitybar-composer.js');
  const androidAsset = fs.readFileSync(androidAssetFile, 'utf8');
  const bundleFile = path.join(__dirname, 'app/src/main/assets/codespace-web/js/app.js');
  const bundle = fs.readFileSync(bundleFile, 'utf8');
  assert.equal(androidAsset, source, 'Android asset module must match canonical src-js module');
  assert.ok(bundle.includes('const runHandle = String(started.runId || started.sessionId || \'\');'),
    'built Android bundle must include the stable run-handle fix');
  const start = source.indexOf('async function runOpenCodeAndroidLocalOnce(');
  const end = source.indexOf('\n/* v46: human-readable duration', start);
  assert.ok(start >= 0 && end > start, 'runOpenCodeAndroidLocalOnce function must exist');
  const fn = source.slice(start, end);
  const pollHelperStart = source.indexOf('function openCodePollDelayMs(');
  const pollHelperEnd = source.indexOf('\n}', pollHelperStart) + 2;
  assert.ok(pollHelperStart >= 0 && pollHelperEnd > pollHelperStart, 'adaptive OpenCode poll helper must exist');
  const pollHelper = source.slice(pollHelperStart, pollHelperEnd);

  const runHandle = 'run_internal_123';
  const openCodeSession = 'ses_created_by_opencode_1234';
  const calls = [];
  let readCount = 0;
  const event = {
    type: 'text',
    sessionID: openCodeSession,
    part: { type: 'text', sessionID: openCodeSession, messageID: 'msg_1', id: 'part_1', text: 'Termux parity works.' }
  };
  const api = async (route, body) => {
    calls.push({ route, body: { ...(body || {}) } });
    if (route === '/opencode/run') {
      assert.equal(body.sessionId, '', 'new chat must not send a fabricated OpenCode session id');
      return { ok: true, runId: runHandle, sessionId: '', state: 'STARTING', started: true, timeoutMs: 10000 };
    }
    if (route === '/opencode/run/read') {
      assert.equal(body.sessionId, runHandle, 'polling must always use the CodeSpace run handle');
      readCount++;
      if (readCount === 1) return { data: JSON.stringify(event) + '\n', next: 300, started: true, exited: false, state: 'RUNNING' };
      return { data: '', next: 300, started: true, exited: true, code: 0, state: 'COMPLETED', stderr: '' };
    }
    if (route === '/opencode/run/probe' || route === '/opencode/run/cancel') {
      assert.equal(body.sessionId, runHandle, 'probe/cancel must use the CodeSpace run handle');
      return { ok: true };
    }
    throw new Error('Unexpected native route: ' + route);
  };

  const context = {
    ocLocalCall: api,
    currentOpenCodeModel: () => 'opencode/hy4-flash-free',
    ocExecLog: () => {},
    setBusy: () => {},
    updateTurnActivity: () => {},
    feedPush: () => 'feed',
    feedSet: () => {},
    maFeed: null,
    ctrl: null,
    S: { openCodeAutoApprove: false, thinkLevel: 'off' },
    Promise, Map, Set, String, Number, Date, Math, JSON,
    setTimeout, clearTimeout,
    DOMException,
    console
  };
  vm.createContext(context);
  vm.runInContext(pollHelper + '\n' + fn + '\nthis.__run = runOpenCodeAndroidLocalOnce;', context, { filename: '19-activitybar-composer.js' });
  const sess = { title: 'test' };
  const result = await context.__run('Say hello', sess);

  assert.equal(result.exitCode, 0);
  assert.equal(result.text, 'Termux parity works.');
  assert.equal(result.sessionId, openCodeSession, 'result must return OpenCode’s real session ID');
  assert.equal(sess.openCodeSessionId, openCodeSession, 'chat session must retain OpenCode’s real session ID');
  assert.equal(result.runId, runHandle);
  assert.equal(calls.filter(c => c.route === '/opencode/run/read').length, 2);
  assert.ok(calls.filter(c => c.route === '/opencode/run/read').every(c => c.body.sessionId === runHandle));
  console.log('PASS new chat sends no fake ses_* id');
  console.log('PASS first JSONL event stores OpenCode-generated ses_* id');
  console.log('PASS subsequent polling keeps using the stable run_* handle');
  console.log('PASS completed result returns both IDs in their correct roles');
  console.log('4/4 OpenCode session-routing runtime checks passed');
})().catch(error => {
  console.error(error && error.stack || error);
  process.exitCode = 1;
});
