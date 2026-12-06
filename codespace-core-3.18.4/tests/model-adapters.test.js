'use strict';
/* Unit tests for src-js/10-model-adapters.js — provider detection, reasoning
 * ("Think") capability handling and the SSE response-stream parser.
 * Real fragment code in a vm sandbox. */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { loadFragments } = require('./helpers/load.cjs');

const { isOpenRouterProvider, normalizeModelReasoningInfo, buildReasoningFields, readSSE, sleepAbortable, createModelUpdateEmitter } =
  loadFragments(['01-core-helpers-state.js', '02-sse-streams.js', '10-model-adapters.js'],
    ['isOpenRouterProvider', 'normalizeModelReasoningInfo', 'buildReasoningFields', 'readSSE', 'sleepAbortable', 'createModelUpdateEmitter']);

/* ---------- isOpenRouterProvider ---------- */
test('isOpenRouterProvider detects OpenRouter by base URL host', () => {
  assert.equal(isOpenRouterProvider({ base: 'https://openrouter.ai/api/v1' }), true);
  assert.equal(isOpenRouterProvider({ base: 'https://api.openrouter.ai/v1' }), true);
  assert.equal(isOpenRouterProvider({ base: 'https://openrouter.ai.evil.example' }), false);
  assert.equal(isOpenRouterProvider({ base: 'https://example.com/v1' }), false);
});
test('isOpenRouterProvider falls back to the provider id when base is missing/invalid', () => {
  assert.equal(isOpenRouterProvider({ id: 'openrouter' }), true);
  assert.equal(isOpenRouterProvider({}), false);
  assert.ok(!isOpenRouterProvider(null), 'null provider is not OpenRouter (returns falsy)');
});

/* ---------- normalizeModelReasoningInfo ---------- */
test('normalizeModelReasoningInfo returns unknown for missing/uncatalogued models', () => {
  const r = normalizeModelReasoningInfo(null, null);
  assert.equal(JSON.stringify(r), JSON.stringify({ catalogued: true, supported: null, efforts: null }));
});
test('normalizeModelReasoningInfo reads explicit flags in all spellings', () => {
  assert.equal(normalizeModelReasoningInfo({ supportsReasoning: true }).supported, true);
  assert.equal(normalizeModelReasoningInfo({ supports_reasoning: true }).supported, true);
  assert.equal(normalizeModelReasoningInfo({ reasoning_supported: false }).supported, false);
  assert.equal(normalizeModelReasoningInfo({ reasoning: false }).supported, false);
  assert.equal(normalizeModelReasoningInfo({ capabilities: { reasoning: true } }).supported, true);
});
test('normalizeModelReasoningInfo derives support from capability arrays and parameters', () => {
  assert.equal(normalizeModelReasoningInfo({ capabilities: ['reasoning', 'tools'] }).supported, true);
  assert.equal(normalizeModelReasoningInfo({ capabilities: ['tools'] }).supported, false,
    'a catalogued capabilities list without reasoning means definitively unsupported');
  assert.equal(normalizeModelReasoningInfo({ supported_parameters: ['tools', 'reasoning_effort'] }).supported, true);
});
test('normalizeModelReasoningInfo: OpenRouter models without metadata cannot reason', () => {
  const r = normalizeModelReasoningInfo({}, { base: 'https://openrouter.ai/api/v1' });
  assert.equal(r.supported, false, 'OpenRouter documents: no reasoning metadata = no controllable reasoning');
});
test('normalizeModelReasoningInfo extracts supported effort levels', () => {
  const r = normalizeModelReasoningInfo({ reasoning: { supported_efforts: ['low', 'high'] } });
  assert.equal(r.supported, true);
  assert.deepEqual(r.efforts, ['low', 'high']);
  const r2 = normalizeModelReasoningInfo({ supportedEfforts: ['medium'] });
  assert.deepEqual(r2.efforts, ['medium']);
});

/* ---------- buildReasoningFields ---------- */
const plain = { base: 'https://api.example.com/v1', model: 'model-x' };
const orouter = { base: 'https://openrouter.ai/api/v1', model: 'vendor/model-x' };

test('buildReasoningFields returns {} for off/invalid levels', () => {
  assert.deepEqual({ ...buildReasoningFields(plain, 'off') }, {});
  assert.deepEqual({ ...buildReasoningFields(plain, 'banana') }, {});
});
test('buildReasoningFields uses reasoning_effort for plain OpenAI-compatible providers', () => {
  const f = buildReasoningFields(plain, 'medium');
  assert.equal(JSON.stringify(f), '{"reasoning_effort":"medium"}');
});
test('buildReasoningFields uses the unified reasoning object for OpenRouter', () => {
  const f = buildReasoningFields(orouter, 'high');
  assert.equal(JSON.stringify(f), '{"reasoning":{"effort":"high"}}');
});
test('buildReasoningFields throws for models catalogued as non-reasoning', () => {
  const p = { ...plain, modelCapabilities: { 'model-x': { supported: false } } };
  assert.throws(() => buildReasoningFields(p, 'medium'), /not supported by the selected model/);
});
test('buildReasoningFields throws when the level is outside the advertised efforts', () => {
  const p = { ...plain, modelCapabilities: { 'model-x': { supported: true, efforts: ['low'] } } };
  assert.throws(() => buildReasoningFields(p, 'high'), /Supported levels: low/);
});
test('buildReasoningFields throws for OpenRouter free/auto dynamic routers', () => {
  const p = { base: 'https://openrouter.ai/api/v1', model: 'openrouter/free' };
  assert.throws(() => buildReasoningFields(p, 'low'), /dynamic router/);
});

/* ---------- readSSE — the response-stream parser used by every provider ---------- */
const enc = new TextEncoder();
function fakeStream(chunks, failAt) {
  let i = 0;
  return {
    headers: { get: () => 'text/event-stream' },
    body: {
      getReader() {
        return {
          read: async () => {
            if (failAt != null && i === failAt) throw new Error('connection reset');
            return i < chunks.length ? { done: false, value: enc.encode(chunks[i++]) } : { done: true };
          },
        };
      },
    },
  };
}

test('readSSE parses JSON data lines split across chunk boundaries', async () => {
  const got = [];
  await readSSE(fakeStream(['data: {"choices":[{"delta":{"con', 'tent":"Hi"}}]}\n\ndata: [DONE]\n\n']),
    j => got.push(j), undefined);
  assert.equal(got.length, 1);
  assert.equal(got[0].choices[0].delta.content, 'Hi');
});

test('readSSE skips comments, [DONE] and invalid JSON, and handles CRLF', async () => {
  const got = [];
  await readSSE(fakeStream(['event: ping\r\ndata: not json\r\ndata: {"j":1}\r\ndata: [DONE]\r\n']),
    j => got.push(j), undefined);
  assert.equal(got.length, 1);
  assert.equal(got[0].j, 1, 'vm-parsed objects are cross-realm, so compare primitives');
});

test('readSSE parses several events buffered in one chunk', async () => {
  const got = [];
  await readSSE(fakeStream(['data: {"n":1}\ndata: {"n":2}\ndata: {"n":3}\n']), j => got.push(j), undefined);
  assert.deepEqual(got.map(x => x.n), [1, 2, 3]);
});

test('readSSE flushes the final data event when EOF has no trailing newline', async () => {
  const got = [];
  await readSSE(fakeStream(['data: {"choices":[{"delta":{"content":"last token"}}]}']), j => got.push(j), undefined);
  assert.equal(got.length, 1);
  assert.equal(got[0].choices[0].delta.content, 'last token');
});

test('readSSE handles CRLF split across chunks and multi-line data fields', async () => {
  const got = [];
  await readSSE(fakeStream(['data: {"answer":\r', '\ndata: 42}\r', '\n\r', '\n']), j => got.push(j), undefined);
  assert.equal(got.length, 1);
  assert.equal(got[0].answer, 42);
});

test('readSSE tags mid-stream connection failures as retryable (inStream)', async () => {
  await assert.rejects(
    () => readSSE(fakeStream(['data: {"a":1}\n\n'], 1), () => {}, undefined),
    e => e.inStream === true && /connection reset/.test(e.message)
  );
});

test('readSSE throws AbortError when the signal aborted during the stream', async () => {
  const ctrl = new AbortController();
  ctrl.abort();
  await assert.rejects(
    () => readSSE(fakeStream(['data: {"a":1}\n\n']), () => {}, ctrl.signal),
    e => e.name === 'AbortError'
  );
});


/* ---------- retry sleep lifecycle ---------- */
test('sleepAbortable removes its abort listener after a normal delay', async () => {
  let added = 0, removed = 0;
  const signal = { aborted: false, addEventListener(type, fn) { if (type === 'abort') { added++; this.listener = fn; } }, removeEventListener(type, fn) { if (type === 'abort' && this.listener === fn) removed++; } };
  await sleepAbortable(1, signal);
  assert.equal(added, 1);
  assert.equal(removed, 1);
});

test('sleepAbortable rejects immediately for an already-aborted signal', async () => {
  const signal = { aborted: true, addEventListener() { throw new Error('must not subscribe'); }, removeEventListener() {} };
  await assert.rejects(sleepAbortable(100, signal), e => e && e.name === 'AbortError');
});

test('sleepAbortable clears its timer and listener when cancelled', async () => {
  let listener, removed = 0;
  const signal = { aborted: false, addEventListener(type, fn) { listener = fn; }, removeEventListener(type, fn) { if (listener === fn) removed++; } };
  const pending = sleepAbortable(10000, signal);
  signal.aborted = true; listener();
  await assert.rejects(pending, e => e && e.name === 'AbortError');
  assert.equal(removed, 1);
});


test('model stream UI updates are coalesced and the final accumulator is flushed', async () => {
  const seen = [];
  const emit = createModelUpdateEmitter(value => seen.push(value.text), 40);
  emit.push({ text: 'a' });
  emit.push({ text: 'ab' });
  emit.push({ text: 'abc' });
  await new Promise(resolve => setTimeout(resolve, 55));
  assert.deepEqual(seen, ['a', 'abc']);
  emit.push({ text: 'final' });
  emit.flush({ text: 'complete' });
  assert.equal(seen.at(-1), 'complete');
  emit.cancel();
});

test('model stream UI emitter cancellation prevents stale delayed updates', async () => {
  const seen = [];
  const emit = createModelUpdateEmitter(value => seen.push(value.text), 80);
  emit.push({ text: 'first' });
  emit.push({ text: 'partial' });
  emit.cancel();
  await new Promise(resolve => setTimeout(resolve, 100));
  assert.deepEqual(seen, ['first']);
});
