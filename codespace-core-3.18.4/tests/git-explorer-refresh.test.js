'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'src-js', '20-git-permissions.js'), 'utf8');
const start = source.indexOf('async function gitRefresh()');
const next = source.indexOf('function gitNote(', start);
assert.ok(start >= 0 && next > start, 'Git refresh function exists');
const gitRefreshSource = source.slice(start, next);

function harness(nextStatus) {
  const G = {
    st: { isRepo: true, branch: 'main', files: [{ path: 'same.txt', work: 'M' }] },
    map: new Map([['same.txt', 'M']]), log: [], branches: [], remotes: [],
    msg: '', note: '', noteBad: false, sig: '', busy: false
  };
  let explorerRefreshes = 0, treeDraws = 0, codeIndexRefreshes = 0, resetArgs = [];
  const ctx = vm.createContext({
    G, B: { ok: true, info: { root: '/workspace' } },
    bcall: async route => { assert.equal(route, '/git/status'); return nextStatus; },
    viewOpen: () => false, updateGitBar() {}, drawGit() {},
    resetExplorerCache: arg => resetArgs.push(arg),
    refreshExplorer: async () => { explorerRefreshes++; },
    refreshCodeIndexStatus: () => { codeIndexRefreshes++; },
    drawTree: () => { treeDraws++; },
    ctrl: false, curView: 'explorer'
  });
  const gitRefresh = new vm.Script('(' + gitRefreshSource + ')').runInContext(ctx);
  return { run: gitRefresh, G, context: ctx, counts: () => ({ explorerRefreshes, treeDraws, codeIndexRefreshes, resetArgs }) };
}

test('Git branch change invalidates the expanded tree and reloads directory contents', async () => {
  const h = harness({ isRepo: true, branch: 'feature/new', ahead: 0, behind: 0, files: [{ path: 'same.txt', work: 'M' }] });
  await h.run();
  assert.equal(h.counts().explorerRefreshes, 1);
  assert.deepEqual(h.counts().resetArgs, [false]);
});

test('Git-added or deleted paths refresh the tree, while status-only marker changes redraw it', async () => {
  const added = harness({ isRepo: true, branch: 'main', ahead: 0, behind: 0, files: [{ path: 'new.txt', work: '?' }] });
  await added.run();
  assert.equal(added.counts().explorerRefreshes, 1);

  const markerOnly = harness({ isRepo: true, branch: 'main', ahead: 0, behind: 0, files: [{ path: 'same.txt', work: 'A' }] });
  await markerOnly.run();
  assert.equal(markerOnly.counts().explorerRefreshes, 0);
  assert.equal(markerOnly.counts().treeDraws, 1);
});

test('successful Git pull explicitly refreshes the Explorer after the status refresh', () => {
  assert.match(source, /if \(kind === 'pull'\) \{[\s\S]*?resetExplorerCache\(false\); await refreshExplorer\(\)/);
});

test('Git branch refresh is not skipped while a Ctrl modifier is held', async () => {
  const h = harness({ isRepo: true, branch: 'feature/new', ahead: 0, behind: 0, files: [{ path: 'same.txt', work: 'M' }] });
  h.context.ctrl = true;
  await h.run();
  assert.equal(h.counts().explorerRefreshes, 1);
});
