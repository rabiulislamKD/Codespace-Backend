'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const root = path.resolve(__dirname, '..', '..');
const source = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/17-terminal.js'), 'utf8');
const html = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/index.html'), 'utf8');
const css = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/css/01-base.css'), 'utf8');

test('Termux-style extra keys are text-only and include essential terminal controls', () => {
  const match = html.match(/<div id="termExtraKeys"[\s\S]*?<\/div>/);
  assert.ok(match, 'extra key strip exists');
  const strip = match[0];
  for (const key of ['ESC', 'CTRL', 'ALT', 'TAB', '-', '/', '|', 'UP', 'DOWN', 'LEFT', 'RIGHT', 'HOME', 'END', 'PGUP', 'PGDN', 'INS', 'DEL']) {
    assert.ok(strip.includes(`data-term-key="${key}"`), `missing ${key}`);
  }
  assert.doesNotMatch(strip, /<svg|<img|icon-/i);
  assert.match(css, /\.term-extra-keys\{[^}]*overflow-x:auto/);
  assert.match(css, /\.term-extra-keys button\{[^}]*background:transparent/);
  assert.match(css, /\.term-extra-keys button\{[^}]*border:0/);
});

test('CTRL maps alphabetic keys to ASCII control bytes', () => {
  const a = source.indexOf('function terminalControlCode(');
  const b = source.indexOf('function clearTerminalModifierButtons(', a);
  assert.ok(a >= 0 && b > a);
  const ctx = { String };
  vm.createContext(ctx);
  vm.runInContext(source.slice(a, b), ctx);
  assert.equal(ctx.terminalControlCode('c'), '\x03');
  assert.equal(ctx.terminalControlCode('D'), '\x04');
  assert.equal(ctx.terminalControlCode('1'), '');
});

test('extra key presses send terminal escape sequences to the active PTY', () => {
  const writes = [];
  const T = { active: 't1', list: [{ id: 't1', pty: true }], extraModifiers: { ctrl: false, alt: false } };
  const ctx = {
    T, $: () => null, activeTerminal: () => T.list[0], queueTermInput: (id, data) => writes.push([id, data]),
    focusActiveTerminal() {}, clearTerminalModifierButtons() {}, document: { querySelector() { return null; }, querySelectorAll() { return { forEach() {} }; } },
    terminalControlCode: key => key.toLowerCase() === 'c' ? '\x03' : ''
  };
  vm.createContext(ctx);
  const a = source.indexOf('function sendTerminalExtraKey(');
  const b = source.indexOf('function installTerminalExtraKeys(', a);
  assert.ok(a >= 0 && b > a);
  vm.runInContext(source.slice(a, b), ctx);
  ctx.sendTerminalExtraKey('ESC');
  ctx.sendTerminalExtraKey('TAB');
  ctx.sendTerminalExtraKey('UP');
  ctx.sendTerminalExtraKey('|');
  ctx.sendTerminalExtraKey('PGUP');
  ctx.sendTerminalExtraKey('PGDN');
  ctx.sendTerminalExtraKey('INS');
  ctx.sendTerminalExtraKey('DEL');
  assert.deepEqual(writes, [['t1', '\x1b'], ['t1', '\t'], ['t1', '\x1b[A'], ['t1', '|'], ['t1', '\x1b[5~'], ['t1', '\x1b[6~'], ['t1', '\x1b[2~'], ['t1', '\x1b[3~']]);
});

test('CTRL and ALT modifiers latch once and clear after the next key', () => {
  const writes = [];
  const T = { active: 't1', list: [{ id: 't1', pty: true }], extraModifiers: { ctrl: false, alt: false } };
  const ctx = {
    T, $: () => null, activeTerminal: () => T.list[0], queueTermInput: (id, data) => writes.push(data), focusActiveTerminal() {}, clearTerminalModifierButtons() {},
    document: { querySelector() { return null; }, querySelectorAll() { return { forEach() {} }; } },
    terminalControlCode: key => key.toLowerCase() === 'c' ? '\x03' : ''
  };
  vm.createContext(ctx);
  const a = source.indexOf('function sendTerminalExtraKey(');
  const b = source.indexOf('function installTerminalExtraKeys(', a);
  vm.runInContext(source.slice(a, b), ctx);
  ctx.sendTerminalExtraKey('CTRL');
  assert.equal(T.extraModifiers.ctrl, true);
  ctx.sendTerminalExtraKey('c');
  assert.deepEqual(writes, ['\x03']);
  assert.equal(T.extraModifiers.ctrl, false);
  ctx.sendTerminalExtraKey('ALT');
  ctx.sendTerminalExtraKey('-');
  assert.deepEqual(writes, ['\x03', '\x1b-']);
  assert.equal(T.extraModifiers.alt, false);
});
