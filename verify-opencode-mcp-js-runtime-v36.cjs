'use strict';
const fs = require('node:fs');
const assert = require('node:assert/strict');
const source = fs.readFileSync('codespace-core-3.18.4/src-js/19-activitybar-composer.js', 'utf8');
const start = source.indexOf('(function installCodeSpaceOpenCodeMcpBridge()');
const end = source.indexOf('\n})();', start);
assert(start >= 0 && end > start, 'canonical MCP bridge IIFE exists');
const bridge = source.slice(start, end + '\n})();'.length);

const callbacks = new Map();
let invoked = [];
let refreshes = 0;
let afterToolCalls = [];
let startedResolve;
const started = new Promise(resolve => { startedResolve = resolve; });
let abortSignal = null;
const context = {
  window: { CodeSpaceNative: { openCodeMcpResult: (id, json) => callbacks.set(String(id), JSON.parse(json)) } },
  S: { agentOn: false },
  turnGroups: new Set(['dev']),
  GROUP_WORDS: { browser: {}, dev: {}, web: {}, skills: {} },
  ensureFresh: async () => { refreshes++; },
  toolDefs: () => [
    { name: 'read_file', description: 'Read workspace file', parameters: { type: 'object', properties: { path: { type: 'string' } }, required: ['path'] } },
    { name: 'write_file', description: 'Write workspace file', parameters: { type: 'object', properties: { path: { type: 'string' }, content: { type: 'string' } } } },
    { name: 'enable_tools', description: 'Internal tool', parameters: { type: 'object' } },
    { name: 'update_plan', description: 'Update CodeSpace plan', parameters: { type: 'object' } },
    { name: 'wait_for_abort', description: 'Test cancellation', parameters: { type: 'object' } }
  ],
  execTool: async (call, signal) => {
    invoked.push(call);
    if (call.name === 'read_file') return { text: 'workspace contents', st: 'ok' };
    if (call.name === 'wait_for_abort') {
      abortSignal = signal;
      startedResolve();
      return new Promise((resolve, reject) => {
        if (signal.aborted) { const e = new Error('aborted'); e.name = 'AbortError'; reject(e); return; }
        signal.addEventListener('abort', () => { const e = new Error('aborted'); e.name = 'AbortError'; reject(e); }, { once: true });
      });
    }
    return { text: 'done', st: 'ok' };
  },
  norm: x => x,
  afterTool: (call, out) => afterToolCalls.push({ call, out }),
  logActivity: () => {},
  AbortController,
  DOMException,
  Promise, Set, Object, String, JSON, Map
};
const install = new Function('window', 'S', 'turnGroups', 'GROUP_WORDS', 'ensureFresh', 'toolDefs', 'execTool', 'norm', 'afterTool', 'logActivity', 'AbortController', 'DOMException', `${bridge}\nObject.defineProperty(window, \"getTurnGroups\", { get: () => turnGroups });`);
install(context.window, context.S, context.turnGroups, context.GROUP_WORDS, context.ensureFresh, context.toolDefs, context.execTool, context.norm, context.afterTool, context.logActivity, AbortController, DOMException);
const dispatch = (id, request) => context.window.__csOpenCodeMcpDispatch(id, JSON.stringify(request));
const waitFor = async predicate => {
  for (let i = 0; i < 300; i++) {
    if (predicate()) return;
    await new Promise(resolve => setTimeout(resolve, 5));
  }
  throw new Error('Timed out waiting for MCP callback');
};

(async () => {
  dispatch('list', { action: 'list' });
  await waitFor(() => callbacks.has('list'));
  const names = callbacks.get('list').tools.map(x => x.name);
  assert.deepEqual(names, ['read_file', 'write_file', 'update_plan', 'wait_for_abort']);
  assert.equal(context.S.agentOn, false);
  assert.deepEqual([...context.window.getTurnGroups], ['dev']);
  assert.ok(refreshes >= 1);

  dispatch('call-read', { action: 'call', requestId: 'req-read', name: 'read_file', arguments: { path: 'README.md' } });
  await waitFor(() => callbacks.has('call-read'));
  assert.equal(callbacks.get('call-read').text, 'workspace contents');
  assert.equal(invoked[0].name, 'read_file');
  assert.deepEqual(JSON.parse(JSON.stringify(invoked[0].args)), { path: 'README.md' });
  assert.equal(afterToolCalls.length, 1, 'OpenCode tool call runs normal CodeSpace afterTool lifecycle');
  assert.equal(afterToolCalls[0].call.name, 'read_file');
  assert.deepEqual(JSON.parse(JSON.stringify(afterToolCalls[0].call.args)), { path: 'README.md' });

  dispatch('call-wait', { action: 'call', requestId: 'req-wait', name: 'wait_for_abort', arguments: {} });
  await started;
  assert.ok(abortSignal && !abortSignal.aborted);
  // A second call waits behind the active call. Cancelling it must mark it before execution.
  dispatch('call-queued', { action: 'call', requestId: 'req-queued', name: 'read_file', arguments: { path: 'must-not-read.txt' } });
  dispatch('cancel-queued', { action: 'cancel', requestId: 'req-queued' });
  await waitFor(() => callbacks.has('cancel-queued'));
  assert.equal(callbacks.get('cancel-queued').text, 'Cancellation queued');
  dispatch('cancel-wait', { action: 'cancel', requestId: 'req-wait' });
  await waitFor(() => callbacks.has('cancel-wait') && callbacks.has('call-wait') && callbacks.has('call-queued'));
  assert.equal(abortSignal.aborted, true, 'MCP cancellation aborts the active CodeSpace tool signal');
  assert.equal(callbacks.get('cancel-wait').text, 'Cancellation requested');
  assert.ok(callbacks.get('call-wait').error, 'cancelled tool returns an error result');
  assert.ok(callbacks.get('call-queued').error, 'queued cancellation prevents queued tool execution');
  assert.equal(invoked.filter(x => x.name === 'read_file').length, 1, 'cancelled queued read_file was never executed');
  assert.equal(context.S.agentOn, false);
  assert.deepEqual([...context.window.getTurnGroups], ['dev']);

  console.log('PASS actual bridge IIFE dynamically lists only current CodeSpace toolDefs');
  console.log('PASS MCP calls execute through CodeSpace execTool with argument fidelity');
  console.log('PASS refresh is awaited before dynamic tool exposure');
  console.log('PASS cancellation bypasses queue, aborts active tools, and blocks queued calls');
  console.log('PASS CodeSpace afterTool lifecycle is invoked after OpenCode tool execution');
  console.log('PASS Agent toggle and tool-group state are restored');
  console.log('6/6 OpenCode MCP JavaScript runtime tests passed');
})().catch(error => { console.error(error); process.exitCode = 1; });
