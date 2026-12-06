const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const source = fs.readFileSync(path.join(__dirname, '..', 'agent-server.js'), 'utf8');
const indexStart = source.indexOf('async function buildCodeIndex()');
const indexEnd = source.indexOf('function codeIndexStatus()', indexStart);
assert.ok(indexStart >= 0 && indexEnd > indexStart, 'code index builder section exists');
const builder = source.slice(indexStart, indexEnd);

test('code index builder yields between file batches', () => {
  assert.match(builder, /processedSinceYield\s*>=\s*16/);
  assert.match(builder, /await new Promise\(resolve => setImmediate\(resolve\)\)/);
});

test('code index reads file metadata and contents asynchronously', () => {
  assert.match(builder, /await fsp\.stat\(f\.full\)/);
  assert.match(builder, /await fsp\.readFile\(f\.full, 'utf8'\)/);
  assert.doesNotMatch(builder, /fs\.(?:statSync|readFileSync)\(f\.full/);
});

test('all index endpoints await async index operations', () => {
  for (const route of ['search', 'symbols', 'references', 'related', 'map']) {
    assert.match(source, new RegExp("case '/index/" + route + "': return send\\(res, 200, await "));
  }
  assert.match(source, /case '\/index\/rebuild': rateLimit\(auditEp\); return send\(res, 200, await buildCodeIndex\(\)\)/);
});

test('concurrent first searches wait for the active index build', () => {
  const ensureStart = source.indexOf('async function ensureCodeIndex()');
  const ensureEnd = source.indexOf('async function codeIndexSearch', ensureStart);
  const ensure = source.slice(ensureStart, ensureEnd);
  assert.match(ensure, /while \(CODE_INDEX\.building\) await new Promise/);
  assert.match(ensure, /if \(!CODE_INDEX\.builtAt \|\| CODE_INDEX\.root !== realRoot\) await buildCodeIndex\(\)/);
});

test('workspace mutations during an index build cannot publish a fresh snapshot', () => {
  const invalidationStart = source.indexOf('function invalidateCodeIndex(reason)');
  const invalidationEnd = source.indexOf('function indexTokens', invalidationStart);
  const invalidation = source.slice(invalidationStart, invalidationEnd);
  assert.match(invalidation, /changeVersion\s*=\s*\(CODE_INDEX\.changeVersion\s*\|\|\s*0\)\s*\+\s*1/);
  assert.doesNotMatch(invalidation, /if\s*\(CODE_INDEX\s*&&\s*CODE_INDEX\.builtAt\)/);
  assert.match(builder, /const buildChangeVersion = CODE_INDEX\.changeVersion \|\| 0/);
  assert.match(builder, /const buildChangeVersion = CODE_INDEX\.changeVersion \|\| 0/);
  assert.match(builder, /currentChangeVersion: CODE_INDEX\.changeVersion \|\| 0/);
  assert.match(builder, /builtRoot: realRoot, currentRoot/);
  assert.match(builder, /CODE_INDEX\.stale = freshness\.stale/);
});

test('index builder uses the tested freshness decision and treats an unavailable root as stale', () => {
  assert.match(source, /require\('\.\/code-index-state\.cjs'\)/);
  assert.match(builder, /assessCodeIndexBuild\(\{/);
  assert.match(builder, /currentRoot = null/);
  assert.match(builder, /CODE_INDEX\.stale = freshness\.stale/);
});
