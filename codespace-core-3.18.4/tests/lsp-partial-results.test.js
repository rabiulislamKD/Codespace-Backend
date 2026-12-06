'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const sourcePath = path.join(__dirname, '..', 'src-js', '24-lsp-partial-results.js');
const source = fs.readFileSync(sourcePath, 'utf8');
let clock = 1_000;
class FakeDate extends Date { static now() { return clock; } }
const context = { window: {}, TextEncoder, Date: FakeDate };
vm.runInNewContext(source, context, { filename: sourcePath });
const api = context.window.CodeSpaceLspPartialResults;
const session = 'lsp_12345678';
const sessionsUsed = new Set();
function create(sessionId, ...args) { sessionsUsed.add(sessionId); return api.create(sessionId, ...args); }
const { afterEach } = require('node:test');
afterEach(() => { for (const id of sessionsUsed) api.clearSession(id); sessionsUsed.clear(); });

test('module exposes explicit bounded collector limits', () => {
  assert.ok(api);
  assert.deepEqual({ ...api.limits }, {
    maxActive: 8,
    maxChunks: 64,
    maxItems: 2000,
    maxBytes: 512 * 1024,
    staleMs: 5 * 60 * 1000
  });
});

test('partial chunks accumulate in order and finish frees the collector', () => {
  const updates = [];
  const c = create(session, items => updates.push([...items]));
  assert.ok(c && c.token.startsWith('codespace-partial-' + session + '-'));
  assert.equal(api.bindRequest(session, c.token, 'codespace-1'), true);
  assert.equal(api.append(session, c.token, [{ label: 'one' }]).accepted, true);
  assert.equal(api.append(session, c.token, [{ label: 'two' }, { label: 'three' }]).accepted, true);
  const result = api.finish(session, c.token);
  assert.deepEqual(Array.from(result.items, x => x.label), ['one', 'two', 'three']);
  assert.equal(result.chunks, 2);
  assert.equal(result.receivedItems, 3);
  assert.equal(result.truncated, false);
  assert.equal(updates.length, 2);
  assert.equal(api.activeCount(), 0);
  assert.equal(api.finish(session, c.token), null);
});


test('completion partial results accept an initial CompletionList followed by item-array chunks', () => {
  const c = create('lsp_completion1', null, null, 'completion');
  assert.ok(c);
  assert.equal(api.append('lsp_completion1', c.token, { isIncomplete: true, items: [{ label: 'first' }] }).accepted, true);
  assert.equal(api.append('lsp_completion1', c.token, [{ label: 'second' }]).accepted, true);
  const result = api.finish('lsp_completion1', c.token);
  assert.deepEqual(Array.from(result.items, x => x.label), ['first', 'second']);
  assert.equal(result.completionList.isIncomplete, true);
  assert.deepEqual(Array.from(result.completionList.items, x => x.label), ['first', 'second']);
});

test('completion envelope is accepted only as the first chunk and only for completion requests', () => {
  const ordinary = create('lsp_refsarray');
  assert.equal(api.append('lsp_refsarray', ordinary.token, { isIncomplete: true, items: [] }).malformed, true);
  const completion = create('lsp_completion2', null, null, 'completion');
  assert.equal(api.append('lsp_completion2', completion.token, [{ label: 'array first' }]).accepted, true);
  assert.equal(api.append('lsp_completion2', completion.token, { isIncomplete: true, items: [] }).malformed, true);
  api.finish('lsp_refsarray', ordinary.token);
  api.finish('lsp_completion2', completion.token);
});

test('partial tokens are isolated by language-server session', () => {
  const a = create('lsp_aaaaaaaa');
  const b = create('lsp_bbbbbbbb');
  assert.ok(a && b);
  assert.equal(api.append('lsp_aaaaaaaa', b.token, [{ label: 'wrong session' }]), null);
  assert.equal(api.append('lsp_aaaaaaaa', a.token, [{ label: 'right session' }]).accepted, true);
  assert.deepEqual(Array.from(api.finish('lsp_aaaaaaaa', a.token).items, x => x.label), ['right session']);
  assert.equal(api.finish('lsp_bbbbbbbb', b.token).items.length, 0);
});

test('active collectors have a hard global cap and capacity returns after finish', () => {
  const created = [];
  for (let i = 0; i < api.limits.maxActive; i++) created.push(create('lsp_cap' + String(i).padStart(4, '0')));
  assert.ok(created.every(Boolean));
  assert.equal(create('lsp_overflow'), null);
  api.finish('lsp_cap0000', created[0].token);
  assert.ok(create('lsp_aftercap'));
  api.clearSession('lsp_cap0001');
  api.clearSession('lsp_cap0002');
  api.clearSession('lsp_cap0003');
  api.clearSession('lsp_cap0004');
  api.clearSession('lsp_cap0005');
  api.clearSession('lsp_cap0006');
  api.clearSession('lsp_cap0007');
  api.clearSession('lsp_aftercap');
  assert.equal(api.activeCount(), 0);
});

test('item limit truncates before accepting an oversized chunk and cancels after request binding', () => {
  const cancels = [];
  const c = create(session, null, requestId => cancels.push(requestId));
  assert.equal(api.append(session, c.token, Array.from({ length: 2001 }, (_, i) => i)).limitReached, true);
  assert.equal(api.bindRequest(session, c.token, 'codespace-22'), true);
  assert.deepEqual(cancels, ['codespace-22']);
  const result = api.finish(session, c.token);
  assert.equal(result.items.length, 0);
  assert.equal(result.truncated, true);
  assert.match(result.reason, /item limit/);
});

test('chunk limit is enforced without accepting the over-limit chunk', () => {
  const c = create(session);
  for (let i = 0; i < api.limits.maxChunks; i++) assert.equal(api.append(session, c.token, []).accepted, true);
  const result = api.append(session, c.token, [{ id: 'too-many-chunks' }]);
  assert.equal(result.limitReached, true);
  assert.equal(result.chunks, api.limits.maxChunks);
  assert.equal(api.finish(session, c.token).truncated, true);
});

test('serialized byte limit rejects an oversized chunk', () => {
  const c = create(session);
  const result = api.append(session, c.token, ['x'.repeat(api.limits.maxBytes)]);
  assert.equal(result.limitReached, true);
  assert.equal(result.bytes, 0);
  assert.match(result.reason, /memory limit/);
  api.finish(session, c.token);
});

test('malformed chunks are marked and request cancellation is triggered', () => {
  const cancels = [];
  const c = create(session, null, requestId => cancels.push(requestId));
  assert.equal(api.bindRequest(session, c.token, 'codespace-23'), true);
  const result = api.append(session, c.token, { items: ['not', 'an', 'array'] });
  assert.equal(result.malformed, true);
  assert.equal(result.truncated, true);
  assert.deepEqual(cancels, ['codespace-23']);
  assert.equal(api.finish(session, c.token).malformed, true);
});

test('request binding accepts only CodeSpace-generated bounded request IDs', () => {
  const c = create(session);
  assert.equal(api.bindRequest(session, c.token, 'foreign-id'), false);
  assert.equal(api.bindRequest(session, c.token, 'codespace-24'), true);
  assert.equal(api.bindRequest(session, c.token, 'codespace-9999999999999999999'), false);
  api.finish(session, c.token);
});

test('clearSession removes only collectors belonging to that session', () => {
  const a = create('lsp_sessiona');
  const b = create('lsp_sessionb');
  api.clearSession('lsp_sessiona');
  assert.equal(api.append('lsp_sessiona', a.token, [{ x: 1 }]), null);
  assert.equal(api.append('lsp_sessionb', b.token, [{ x: 2 }]).accepted, true);
  assert.equal(api.finish('lsp_sessionb', b.token).items.length, 1);
});


test('ordered response barrier waits for the pump marker and keeps its marker map bounded', async () => {
  const uiPath = path.join(__dirname, '..', 'src-js', '24-vscode-marketplace.js');
  const ui = fs.readFileSync(uiPath, 'utf8');
  const start = ui.indexOf('const ANDROID_LSP_PROCESSED_RESPONSE_LIMIT=128;');
  const end = ui.indexOf('function androidLspProgressMap', start);
  assert.ok(start >= 0 && end > start);
  const snippet = 'const androidLspProcessedResponses=new Map();\n' + ui.slice(start, end) + '\nglobalThis.__barrier={mark:androidLspMarkResponseProcessed,wait:androidLspAwaitPumpResponse};';
  const barrierContext = { Date, Map, Set, sleep: ms => new Promise(resolve => setTimeout(resolve, ms)) };
  vm.runInNewContext(snippet, barrierContext, { filename: uiPath });
  const barrier = barrierContext.__barrier;
  const pending = barrier.wait('lsp_barrier', 'codespace-9', 200);
  setTimeout(() => barrier.mark('lsp_barrier', 'codespace-9'), 25);
  assert.equal(await pending, true);
  assert.equal(await barrier.wait('lsp_barrier', 'codespace-9', 20), false);
  for (let i = 0; i < 130; i++) barrier.mark('lsp_barrier', 'codespace-' + (i + 10));
  assert.equal(await barrier.wait('lsp_barrier', 'codespace-10', 20), false);
  assert.equal(await barrier.wait('lsp_barrier', 'codespace-139', 20), true);
});

test('stale collectors expire during pruning', () => {
  const c = create('lsp_stalecollector');
  clock += api.limits.staleMs + 1;
  assert.equal(api.activeCount(), 0);
  assert.equal(api.append('lsp_stalecollector', c.token, [{ late: true }]), null);
});
