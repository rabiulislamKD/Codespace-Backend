'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '..', 'src-js', '01-core-helpers-state.js'), 'utf8');
const persistenceSource = source.slice(0, source.indexOf('/* ================= authenticated server-sent event streams'));

function makeHarness({ transactionDelay = 4, failTransactions = 0 } = {}) {
  const listeners = { window: {}, document: {} };
  const writes = new Map();
  let transactionCount = 0;
  const fakeDb = {
    transaction(_name, _mode) {
      transactionCount++;
      const operations = [];
      const tx = {
        error: null,
        objectStore() {
          return {
            put(value) { operations.push(() => writes.set(value.id, value)); },
            delete(key) { operations.push(() => writes.delete(key)); },
            getAllKeys() {
              const request = { result: [], onsuccess: null };
              operations.push(() => {
                request.result = [...writes.keys()];
                if (typeof request.onsuccess === 'function') request.onsuccess();
              });
              return request;
            }
          };
        }
      };
      setTimeout(() => {
        try {
          if (failTransactions > 0) { failTransactions--; tx.error = new Error('simulated IndexedDB transaction failure'); if (typeof tx.onerror === 'function') tx.onerror(); return; }
          for (let i = 0; i < operations.length; i++) operations[i]();
          if (typeof tx.oncomplete === 'function') tx.oncomplete();
        } catch (error) {
          tx.error = error;
          if (typeof tx.onerror === 'function') tx.onerror();
        }
      }, transactionDelay);
      return tx;
    }
  };
  const local = new Map();
  const context = {
    console,
    Promise,
    Map,
    Set,
    Date,
    Math,
    Number,
    String,
    Object,
    Array,
    JSON,
    Error,
    setTimeout,
    clearTimeout,
    window: { indexedDB: {}, addEventListener(name, cb) { listeners.window[name] = cb; } },
    document: {
      hidden: false,
      addEventListener(name, cb) { listeners.document[name] = cb; },
      documentElement: { setAttribute() {}, style: { setProperty() {} } }
    },
    localStorage: {
      getItem(key) { return local.has(key) ? local.get(key) : null; },
      setItem(key, value) { local.set(key, String(value)); },
      removeItem(key) { local.delete(key); }
    }
  };
  context.globalThis = context;
  const expose = `\n;globalThis.__persistenceTest = {
    setDb(db) { sessionDbPromise = Promise.resolve(db); },
    setReady(value) { idbBooted = !!value; },
    setSessions(value) { sessions = value; },
    saveSessionsLocal,
    flushQueuedSessionPersistence,
    getDirty() { return idbSaveDirty; },
    getRunning() { return idbSaveRunning; },
    getTimer() { return idbSaveTimer; }
  };`;
  vm.runInNewContext(persistenceSource + expose, context, { timeout: 1000 });
  context.__persistenceTest.setDb(fakeDb);
  context.__persistenceTest.setReady(true);
  return { api: context.__persistenceTest, writes, listeners, local, get transactionCount() { return transactionCount; } };
}

const wait = ms => new Promise(resolve => setTimeout(resolve, ms));

test('bursty chat updates are coalesced into one latest-state IndexedDB transaction', async () => {
  const h = makeHarness();
  const session = { id: 's1', title: 'Chat', updated: 1, messages: [{ role: 'assistant', content: '0' }] };
  h.api.setSessions([session]);
  for (let i = 1; i <= 45; i++) {
    session.messages[0].content = String(i);
    session.updated = i;
    h.api.saveSessionsLocal();
  }
  assert.equal(h.transactionCount, 0, 'writes should be deferred during a burst');
  await wait(240);
  assert.equal(h.transactionCount, 1, 'one transaction should persist the burst');
  assert.equal(h.writes.get('s1').messages[0].content, '45', 'latest message must be retained');
});

test('mutations during an active transaction trigger a second fresh snapshot', async () => {
  const h = makeHarness({ transactionDelay: 60 });
  const session = { id: 's1', title: 'Chat', updated: 1, messages: [{ role: 'assistant', content: 'before' }] };
  h.api.setSessions([session]);
  h.api.saveSessionsLocal();
  await wait(190); // first transaction has started but is still pending
  session.messages[0].content = 'during-write';
  session.updated = 2;
  h.api.saveSessionsLocal();
  await wait(150);
  assert.equal(h.transactionCount, 2, 'a mutation during a write must be persisted in a follow-up transaction');
  assert.equal(h.writes.get('s1').messages[0].content, 'during-write');
});

test('deleting a session removes its IndexedDB record after coalesced persistence', async () => {
  const h = makeHarness();
  h.api.setSessions([{ id: 'old', title: 'Old', updated: 1, messages: [] }]);
  h.api.saveSessionsLocal();
  await wait(220);
  assert.equal(h.writes.has('old'), true);
  h.api.setSessions([]);
  h.api.saveSessionsLocal();
  await wait(220);
  assert.equal(h.writes.has('old'), false);
});

test('pagehide flushes a pending debounced IndexedDB write immediately', async () => {
  const h = makeHarness();
  h.api.setSessions([{ id: 's1', title: 'Chat', updated: 1, messages: [{ role: 'user', content: 'flush me' }] }]);
  h.api.saveSessionsLocal();
  assert.ok(h.api.getTimer(), 'a debounce timer should be pending');
  h.listeners.window.pagehide();
  await wait(20);
  assert.equal(h.transactionCount, 1);
  assert.equal(h.writes.get('s1').messages[0].content, 'flush me');
});

test('failed IndexedDB transactions retain dirty state and retry with backoff', async () => {
  const h = makeHarness({ failTransactions: 1 });
  h.api.setSessions([{ id: 'retry', title: 'Retry', updated: 1, messages: [{ role: 'assistant', content: 'recover me' }] }]);
  h.api.saveSessionsLocal();
  await wait(240);
  assert.equal(h.transactionCount, 1, 'initial transaction should be attempted');
  assert.equal(h.api.getDirty(), true, 'failed write must remain dirty');
  await wait(1700);
  assert.equal(h.transactionCount, 2, 'transient failure should trigger a retry');
  assert.equal(h.writes.get('retry').messages[0].content, 'recover me', 'retry must persist the latest snapshot');
  assert.equal(h.api.getDirty(), false);
});

test('compact localStorage recovery copy is still updated immediately', () => {
  const h = makeHarness();
  const messages = Array.from({ length: 40 }, (_, i) => ({ role: 'user', content: `message-${i}` }));
  h.api.setSessions([{ id: 's1', title: 'Chat', updated: 1, messages }]);
  h.api.saveSessionsLocal();
  const stored = JSON.parse(h.local.get('agent3.sessions'));
  assert.equal(stored.length, 1);
  assert.equal(stored[0].messages.length, 32, 'localStorage remains the compact fallback copy');
  assert.equal(stored[0].messages.at(-1).content, 'message-39');
});
