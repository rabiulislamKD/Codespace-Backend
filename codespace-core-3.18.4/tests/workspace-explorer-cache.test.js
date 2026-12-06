'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const src = fs.readFileSync(path.join(__dirname, '..', 'src-js', '16-explorer.js'), 'utf8');
const resetStart = src.indexOf('function resetExplorerCache(');
const resetEnd = src.indexOf('function workspaceLabel(', resetStart);
const refreshStart = src.indexOf('async function refreshExplorer()');
const refreshEnd = src.indexOf("$('expRefresh')", refreshStart);
assert.ok(resetStart >= 0 && resetEnd > resetStart, 'explorer cache lifecycle functions exist');
assert.ok(refreshStart >= 0 && refreshEnd > refreshStart, 'explorer refresh function exists');
const lifecycleCode = src.slice(resetStart, resetEnd) + '\n' + src.slice(refreshStart, refreshEnd);

function harness(fsList) {
  const exp = { open: new Set(['']), cache: new Map(), errors: new Map(), generation: 0, requestSerial: 0, requests: new Map() };
  let draws = 0;
  const context = vm.createContext({
    exp, fsList, Promise, Number, Map, Set,
    B: { ok: true, info: { root: '/workspace-a' } }, dirHandle: null,
    drawTree() { draws++; }
  });
  const api = new vm.Script('(function(){' + lifecycleCode + '; return { resetExplorerCache, loadDir, refreshExplorer };})()').runInContext(context);
  return { ...api, exp, draws: () => draws, context };
}
function deferred() {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
}
const names = cache => [...(cache.get('') || [])].map(x => x.name);

test('newer directory response wins when earlier request resolves last', async () => {
  const first = deferred(), second = deferred(); let call = 0;
  const h = harness(() => (++call === 1 ? first.promise : second.promise));
  const oldRequest = h.loadDir('');
  const newRequest = h.loadDir('');
  second.resolve(['current.kt']); await newRequest;
  first.resolve(['outdated.kt']); await oldRequest;
  assert.deepEqual(names(h.exp.cache), ['current.kt']);
  assert.equal(h.exp.requests.size, 0);
});

test('workspace reset rejects a response started for the previous root', async () => {
  const old = deferred(), current = deferred(); let call = 0;
  const h = harness(() => (++call === 1 ? old.promise : current.promise));
  const oldRequest = h.loadDir('');
  h.resetExplorerCache(true);
  const newRequest = h.loadDir('');
  current.resolve(['new-workspace.txt']); await newRequest;
  old.resolve(['old-workspace-secret.txt']); await oldRequest;
  assert.deepEqual(names(h.exp.cache), ['new-workspace.txt']);
  assert.equal(h.exp.generation, 1);
});

test('late failure from an older request cannot erase a newer successful listing', async () => {
  const first = deferred(), second = deferred(); let call = 0;
  const h = harness(() => (++call === 1 ? first.promise : second.promise));
  const oldRequest = h.loadDir('');
  const newRequest = h.loadDir('');
  second.resolve(['ok.txt']); await newRequest;
  first.reject(new Error('stale provider failure')); await oldRequest;
  assert.deepEqual(names(h.exp.cache), ['ok.txt']);
  assert.equal(h.exp.errors.has(''), false);
});

test('refresh from an old workspace does not redraw over a newer workspace', async () => {
  const pending = deferred();
  const h = harness(() => pending.promise);
  const refresh = h.refreshExplorer();
  h.resetExplorerCache(true);
  pending.resolve(['old-root.txt']);
  await refresh;
  assert.equal(h.draws(), 0);
  assert.equal(h.exp.cache.has(''), false);
});

test('invalid folder-list responses stay visible as errors instead of looking empty', async () => {
  const h = harness(async () => ({ entries: ['not-the-contract.txt'] }));
  await h.loadDir('');
  assert.equal(h.exp.errors.has(''), true);
  assert.match(h.exp.errors.get(''), /invalid response/i);
});

test('a normal refresh updates the cache and redraws once', async () => {
  const h = harness(async () => ['fresh.txt']);
  await h.refreshExplorer();
  assert.deepEqual(names(h.exp.cache), ['fresh.txt']);
  assert.equal(h.draws(), 1);
});
