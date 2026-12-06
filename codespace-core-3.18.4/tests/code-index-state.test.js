'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { assessCodeIndexBuild } = require('../code-index-state.cjs');
const { loadServerFunctions } = require('./helpers/load.cjs');

test('unchanged workspace and version publish a fresh index', () => {
  assert.deepEqual(assessCodeIndexBuild({ buildChangeVersion: 4, currentChangeVersion: 4, builtRoot: '/repo', currentRoot: '/repo' }), {
    changedDuringBuild: false, rootChangedDuringBuild: false, stale: false, staleReason: ''
  });
});

test('a mutation during the scan leaves the published snapshot stale', () => {
  const state = assessCodeIndexBuild({ buildChangeVersion: 4, currentChangeVersion: 5, builtRoot: '/repo', currentRoot: '/repo' });
  assert.equal(state.stale, true);
  assert.equal(state.changedDuringBuild, true);
  assert.equal(state.staleReason, 'workspace changed during index build');
});

test('switching or closing the workspace during a scan leaves it stale', () => {
  for (const currentRoot of ['/other-repo', null]) {
    const state = assessCodeIndexBuild({ buildChangeVersion: 4, currentChangeVersion: 4, builtRoot: '/repo', currentRoot });
    assert.equal(state.stale, true);
    assert.equal(state.rootChangedDuringBuild, true);
  }
});

test('the real invalidation function increments version even before first build', () => {
  const CODE_INDEX = { builtAt: 0, stale: false, changeVersion: 0 };
  const { invalidateCodeIndex } = loadServerFunctions(['invalidateCodeIndex'], { CODE_INDEX });
  invalidateCodeIndex('test mutation before first build');
  assert.equal(CODE_INDEX.changeVersion, 1);
  assert.equal(CODE_INDEX.stale, true);
  assert.equal(CODE_INDEX.staleReason, 'test mutation before first build');
});
