'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'src-js/uwb-connector.js'), 'utf8');

class FakeWebSocket {
  static OPEN = 1;
  static CLOSED = 3;
  static instances = [];
  constructor(url) { this.url = url; this.readyState = 0; FakeWebSocket.instances.push(this); }
  open() { this.readyState = FakeWebSocket.OPEN; this.onopen?.(); }
  send(payload) { this.lastSent = JSON.parse(payload); }
  receive(message) { this.onmessage?.({ data: JSON.stringify(message) }); }
  close(code = 1000, reason = '') {
    this.readyState = FakeWebSocket.CLOSED;
    this.onclose?.({ code, reason });
  }
}

function loadBrowserConnector() {
  FakeWebSocket.instances = [];
  let timerId = 0;
  const activeTimers = new Set();
  const timers = new Map();
  const context = {
    window: {}, WebSocket: FakeWebSocket, console: { log() {}, warn() {}, error() {} },
    setTimeout(fn, ms) { const id = ++timerId; activeTimers.add(id); timers.set(id, { fn, ms }); return id; },
    clearTimeout(id) { activeTimers.delete(id); timers.delete(id); }
  };
  vm.runInNewContext(source, context, { filename: 'uwb-connector.js' });
  return {
    connector: context.window.UWBConnector, activeTimers, context,
    runTimer(ms) { const entry = [...timers.entries()].find(([, timer]) => timer.ms === ms); assert.ok(entry, `missing ${ms}ms timer`); const [id, timer] = entry; timers.delete(id); activeTimers.delete(id); timer.fn(); }
  };
}

test('browser dynamic import registers a callable connector on window', () => {
  const { connector } = loadBrowserConnector();
  assert.ok(connector);
  assert.equal(typeof connector.connect, 'function');
  assert.equal(typeof connector.call, 'function');
  assert.equal(typeof connector.isConnected, 'function');
});

test('UWB response and AbortSignal settle requests and clear their timeout handles', async () => {
  const { connector, activeTimers } = loadBrowserConnector();
  const connecting = connector.connect('ws://127.0.0.1:18764', 'test-token');
  const socket = FakeWebSocket.instances.at(-1);
  socket.open();
  await connecting;

  const response = connector.call('ping', { t: 1 });
  const request = socket.lastSent;
  assert.equal(activeTimers.size, 1);
  socket.receive({ id: request.id, result: { pong: true } });
  assert.equal((await response).pong, true);
  assert.equal(activeTimers.size, 0, 'successful response must clear its 60-second timeout');

  const controller = new AbortController();
  const aborted = connector.call('ping', { t: 2 }, controller.signal);
  assert.equal(activeTimers.size, 1);
  controller.abort();
  await assert.rejects(aborted, /aborted/i);
  assert.equal(activeTimers.size, 0, 'aborted request must clear its 60-second timeout');
  connector.disconnect();
});

test('a socket closed before onopen rejects connect and permits a later retry', async () => {
  const { connector, activeTimers } = loadBrowserConnector();
  const failedConnect = connector.connect('ws://127.0.0.1:18764', 'test-token');
  const first = FakeWebSocket.instances.at(-1);
  first.close(1006, 'connect failed');
  await assert.rejects(failedConnect, /closed before connecting/i);

  const nextConnect = connector.connect('ws://127.0.0.1:18764', 'test-token');
  const second = FakeWebSocket.instances.at(-1);
  assert.notEqual(second, first);
  second.open();
  await nextConnect;
  connector.disconnect();
  assert.equal(activeTimers.size, 0, 'disconnect must clear reconnect timers');
});


test('connection handshake has a bounded timeout and clears it on settlement', async () => {
  const { connector, activeTimers, runTimer } = loadBrowserConnector();
  const connecting = connector.connect('ws://127.0.0.1:18764', 'test-token');
  assert.equal(activeTimers.size, 1);
  runTimer(20000);
  await assert.rejects(connecting, /connection timed out/i);
  connector.disconnect();
  assert.equal(activeTimers.size, 0, 'timeout, reconnect and disconnect timers must all be cleared');
});
