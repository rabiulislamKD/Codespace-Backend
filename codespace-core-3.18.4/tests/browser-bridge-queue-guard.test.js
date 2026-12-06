'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const server = fs.readFileSync(path.resolve(__dirname, '..', 'agent-server.js'), 'utf8');

test('browser bridge bounds outstanding commands before allocating timers and queue entries', () => {
  assert.match(server, /const BRIDGE_MAX_PENDING = 64/);
  const call = server.slice(server.indexOf('function bridgeCall(b)'), server.indexOf('const infoObj'));
  assert.match(call, /if \(BRIDGE\.pending\.size >= BRIDGE_MAX_PENDING\) throw new Error/);
  assert.ok(call.indexOf('BRIDGE.pending.size >= BRIDGE_MAX_PENDING') < call.indexOf('return new Promise(resolve =>'));
  assert.match(call, /BRIDGE\.queue\.push\(\{ id, action: String\(b\.action\), args \}\)/);
});

test('browser bridge still removes timed-out commands from both pending map and queue', () => {
  const call = server.slice(server.indexOf('function bridgeCall(b)'), server.indexOf('const infoObj'));
  assert.match(call, /BRIDGE\.pending\.delete\(id\)/);
  assert.match(call, /BRIDGE\.queue = BRIDGE\.queue\.filter\(c => c\.id !== id\)/);
});
