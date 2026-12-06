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

function extract(start, end) {
  const a = source.indexOf(start), b = source.indexOf(end, a + start.length);
  assert.ok(a >= 0 && b > a, `could not locate ${start}`);
  return source.slice(a, b);
}

test('terminal command editor is inline at the prompt with no separate composer or Send control', () => {
  assert.match(html, /id="termScreen"/);
  assert.match(html, /id="termPromptLine" class="term-prompt-line"><span class="prompt" id="termPrompt">[\s\S]*?<input id="termCmd" class="term-inline-input"/);
  assert.doesNotMatch(html, /id="termInputEcho"|id="termInputCursor"|id="termSend"|id="termIn"/);
  assert.match(css, /\.term-inline-input\{[^}]*flex:1 1 auto[^}]*background:transparent/);
  assert.match(css, /\.term-key-capture\{[^}]*pointer-events:none/);
  assert.match(css, /\.term-screen\[hidden\]\{display:none!important\}/);
});

test('PTY keyboard editing sends inserted text and backspace in order', async () => {
  const writes = [];
  const T = { active: 't1', list: [{ id: 't1', pty: true, shell: 'bash' }], drafts: { t1: '' } };
  const field = { value: '' };
  const ctx = { T, $, queueTermInput: (id, data) => writes.push({ id, data }), renderTerminalInput() {}, Array };
  function $(id) { return id === 'termCmd' ? field : null; }
  vm.createContext(ctx);
  vm.runInContext(extract('function activeTerminal()', 'async function submitTermCommand()'), ctx);

  field.value = 'e'; ctx.onTerminalInput({ target: field, inputType: 'insertText', data: 'e', isComposing: false });
  field.value = 'ec'; ctx.onTerminalInput({ target: field, inputType: 'insertText', data: 'c', isComposing: false });
  field.value = 'e'; ctx.onTerminalInput({ target: field, inputType: 'deleteContentBackward', data: null, isComposing: false });
  assert.deepEqual(writes, [
    { id: 't1', data: 'e' },
    { id: 't1', data: 'c' },
    { id: 't1', data: '\x7f' }
  ]);
});


test('PTY IME composition and final input event do not duplicate inserted text', () => {
  const writes = [];
  const T = { active: 't1', list: [{ id: 't1', pty: true, shell: 'bash' }], drafts: { t1: '' } };
  const field = { value: '' };
  const ctx = { T, $, queueTermInput: (id, data) => writes.push({ id, data }), renderTerminalInput() {}, Array };
  function $(id) { return id === 'termCmd' ? field : null; }
  vm.createContext(ctx);
  vm.runInContext(extract('function activeTerminal()', 'async function submitTermCommand()'), ctx);
  field.value = 'বাংলা';
  ctx.onTerminalInput({ target: field, isComposing: true });
  assert.equal(writes.length, 0);
  ctx.onTerminalInput({ target: field, isComposing: false }); // compositionend
  ctx.onTerminalInput({ target: field, inputType: 'insertText', data: 'বাংলা', isComposing: false }); // IME final input
  assert.deepEqual(writes, [{ id: 't1', data: 'বাংলা' }]);
});

test('PTY Enter key submits carriage return directly to the active terminal', () => {
  const writes = [];
  const handlers = {};
  const field = { value: 'echo PTY_OK', addEventListener(name, fn) { handlers[name] = fn; } };
  const T = { active: 't1', list: [{ id: 't1', pty: true, shell: 'bash' }], drafts: { t1: 'echo PTY_OK' }, xterms: new Map() };
  const ctx = {
    T, $: id => id === 'termCmd' ? field : null, activeTerminal() { return T.list[0]; },
    syncPtyDraft(f) { T.drafts.t1 = f.value || ''; }, queueTermInput(id, data) { writes.push({ id, data }); },
    renderTerminalInput() {}, onTerminalInput() {}, focusTerminalInput() {},
    submitTermCommand: async () => { throw new Error('PTY Enter must not use pipe submission'); }, installTerminalExtraKeys() {}
  };
  vm.createContext(ctx);
  vm.runInContext("const termCmdField = $('termCmd');\n" + extract("termCmdField.addEventListener('input'", "$('termScreen').addEventListener('click'"), ctx);
  let prevented = false;
  handlers.keydown({ key: 'Enter', target: field, preventDefault() { prevented = true; } });
  assert.equal(prevented, true);
  assert.deepEqual(writes, [{ id: 't1', data: '\r' }]);
  assert.equal(field.value, '');
  assert.equal(T.drafts.t1, '');
});

test('PTY input queue batches printable keystrokes and flushes immediately at Enter', async () => {
  const order = [];
  const T = { inputQueues: new Map() };
  const ctx = { T, bTermWrite: async (id, data) => { await Promise.resolve(); order.push(data); }, setTimeout, clearTimeout, Promise };
  vm.createContext(ctx);
  vm.runInContext(extract('function scheduleTermInputFlush', 'async function ensureXterm(t)'), ctx);
  await Promise.all([ctx.queueTermInput('t1', 'e'), ctx.queueTermInput('t1', 'c'), ctx.queueTermInput('t1', 'h'), ctx.queueTermInput('t1', 'o'), ctx.queueTermInput('t1', ' '), ctx.queueTermInput('t1', 'P'), ctx.queueTermInput('t1', 'T'), ctx.queueTermInput('t1', 'Y'), ctx.queueTermInput('t1', '_'), ctx.queueTermInput('t1', 'O'), ctx.queueTermInput('t1', 'K'), ctx.queueTermInput('t1', '\r')]);
  assert.deepEqual(order, ['echo PTY_OK\r']);
  assert.equal(T.inputQueues.size, 0);
});


test('PTY input batches remain ordered when a prior bridge write is still in flight', async () => {
  const order = [];
  let releaseFirst, markFirstStarted;
  const firstStarted = new Promise(resolve => { markFirstStarted = resolve; });
  const T = { inputQueues: new Map() };
  const ctx = {
    T, Promise, setTimeout, clearTimeout,
    bTermWrite: async (id, data) => {
      order.push(data);
      if (order.length === 1) {
        markFirstStarted();
        await new Promise(resolve => { releaseFirst = resolve; });
      }
    }
  };
  vm.createContext(ctx);
  vm.runInContext(extract('function scheduleTermInputFlush', 'async function ensureXterm(t)'), ctx);
  const first = ctx.queueTermInput('t1', 'a');
  await firstStarted;
  const second = ctx.queueTermInput('t1', 'b');
  const enter = ctx.queueTermInput('t1', '\r');
  assert.deepEqual(order, ['a']);
  releaseFirst();
  await Promise.all([first, second, enter]);
  assert.deepEqual(order, ['a', 'b\r']);
  assert.equal(T.inputQueues.size, 0);
});

test('PTY input failures are surfaced and are not acknowledged as successful writes', async () => {
  const notices = [];
  const T = { inputQueues: new Map() };
  const ctx = {
    T, Promise, setTimeout, clearTimeout,
    bTermWrite: async () => { throw new Error('permission denied'); },
    queueTermOutput: (id, text) => notices.push({ id, text })
  };
  vm.createContext(ctx);
  vm.runInContext(extract('function scheduleTermInputFlush', 'async function ensureXterm(t)'), ctx);
  await assert.rejects(ctx.queueTermInput('t1', '\r'), /permission denied/);
  assert.equal(notices.length, 1);
  assert.equal(notices[0].id, 't1');
  assert.match(notices[0].text, /Terminal input failed: permission denied/);
  assert.equal(T.inputQueues.size, 0);
});

test('terminal bridge permission denial is converted into a rejected PTY write', async () => {
  const ctx = {
    bApproved: async () => ({ st: 'err', text: 'User denied this operation.' }),
    console: { warn() {} }
  };
  vm.createContext(ctx);
  vm.runInContext(extract('async function bTermWrite(', 'function scheduleTermInputFlush('), ctx);
  await assert.rejects(ctx.bTermWrite('t1', 'ls\r'), /User denied this operation/);
});

test('plain output renderer appends incrementally and keeps the display bounded', () => {
  class TextNode {
    constructor(data, parent) { this.data = data; this.parentNode = parent; }
    appendData(value) { this.data += value; }
    deleteData(offset, count) { this.data = this.data.slice(0, offset) + this.data.slice(offset + count); }
    get length() { return this.data.length; }
  }
  const out = { scrollHeight: 0, scrollTop: 0, clientHeight: 80, firstChild: null };
  Object.defineProperty(out, 'textContent', {
    get() { return this.firstChild ? this.firstChild.data : ''; },
    set(value) { this.firstChild = value ? new TextNode(String(value), this) : null; }
  });
  const T = { active: 't1', text: { t1: 'abc' }, renderedTermId: null, renderedNode: null };
  const ctx = { T, $: id => id === 'termOut' ? out : null, document: { createTextNode: value => new TextNode(value, out) } };
  vm.createContext(ctx);
  vm.runInContext(extract('function appendTermOutput(id, chunk)', 'function fillTermShells()'), ctx);
  ctx.appendTermOutput('t1', 'abc');
  T.text.t1 += 'def';
  ctx.appendTermOutput('t1', 'def');
  assert.equal(out.textContent, 'abcdef');
  const large = 'x'.repeat(120500);
  T.text.t1 = (T.text.t1 + large).slice(-120000);
  ctx.appendTermOutput('t1', large);
  assert.equal(out.textContent.length, 120000);
  assert.equal(out.textContent, T.text.t1);
});

test('pipe fallback Enter sends a command with a newline and displays it at the prompt', async () => {
  const calls = [];
  const field = { value: 'echo PTY_OK' };
  const T = { active: 't1', list: [{ id: 't1', pty: false, shell: 'bash' }], drafts: { t1: 'echo PTY_OK' }, text: {}, hist: [], hi: 0 };
  const ctx = {
    T, B: { ok: true }, $: id => id === 'termCmd' ? field : null,
    renderTerminalInput() {}, focusTerminalInput() {}, focusActiveTerminal() {}, activeTerminal() { return T.list.find(t => t.id === T.active) || null; },
    terminalPromptText() { return '~ $ '; }, drawTermOut() {}, addErr() {},
    bApproved: async (path, body) => { calls.push({ path, body }); return { ok: true }; },
    newTerm: async () => {}, queueTermInput() {}
  };
  vm.createContext(ctx);
  ctx.syncPtyDraft = field => {
    const t = T.list.find(x => x.id === T.active);
    if (t && t.pty && field.value) writes.push(field.value);
    if (t) T.drafts[t.id] = field.value || '';
  };
  vm.runInContext('let termCommandPending = false;\n' + extract('async function submitTermCommand()', 'const termCmdField'), ctx);
  await vm.runInContext('submitTermCommand()', ctx);
  assert.equal(calls.length, 1);
  assert.equal(calls[0].path, '/term/write');
  assert.equal(calls[0].body.id, 't1');
  assert.equal(calls[0].body.data, 'echo PTY_OK\n');
  assert.match(T.text.t1, /~ \$ echo PTY_OK\n/);
  assert.equal(field.value, '');
});

test('programmatic Run Active File command uses the PTY input path', async () => {
  const writes = [];
  const field = { value: 'node app.js' };
  const T = { active: 't1', list: [{ id: 't1', pty: true, shell: 'bash' }], drafts: { t1: '' }, text: {}, hist: [], hi: 0 };
  const ctx = {
    T, B: { ok: true }, $: id => id === 'termCmd' ? field : null,
    renderTerminalInput() {}, focusTerminalInput() {}, focusActiveTerminal() {}, activeTerminal() { return T.list.find(t => t.id === T.active) || null; },
    terminalPromptText() { return '~ $ '; }, drawTermOut() {}, addErr() {}, bApproved: async () => ({ ok: true }),
    newTerm: async () => {}, queueTermInput: (id, data) => writes.push(data)
  };
  vm.createContext(ctx);
  ctx.syncPtyDraft = field => {
    const t = T.list.find(x => x.id === T.active);
    if (t && t.pty && field.value) writes.push(field.value);
    if (t) T.drafts[t.id] = field.value || '';
  };
  vm.runInContext('let termCommandPending = false;\n' + extract('async function submitTermCommand()', 'const termCmdField'), ctx);
  await vm.runInContext('submitTermCommand()', ctx);
  assert.deepEqual(writes, ['node app.js', '\r']);
  assert.equal(field.value, '');
});


test('xterm renderer mounts successfully, restores pre-mount output, and fits the Android view', async () => {
  const T = { active: 't1', xterms: new Map(), text: { t1: 'boot\n' }, fallbackAltScreen: new Set(['t1']), fallbackControlCarry: new Map(), extraModifiers: {} };
  const children = [];
  const host = { appendChild(node) { node.parentNode = this; children.push(node); }, removeChild(node) { children.splice(children.indexOf(node), 1); node.parentNode = null; } };
  const mount = { dataset: {}, style: {}, parentNode: null };
  const termEvents = {};
  let fitted = 0, focused = 0, restored = '';
  class FakeTerminal {
    constructor() { this.options = null; }
    loadAddon(addon) { this.addon = addon; }
    open(node) { this.mount = node; }
    onData(fn) { termEvents.data = fn; }
    attachCustomKeyEventHandler(fn) { termEvents.key = fn; }
    onResize(fn) { termEvents.resize = fn; }
    write(text) { restored += text; }
    focus() { focused++; }
  }
  class FakeFitAddon { fit() { fitted++; } }
  const ctx = {
    T, loadXtermAssets: async () => true, $: id => id === 'termXterm' ? host : null,
    document: { createElement: () => mount }, window: { Terminal: FakeTerminal, FitAddon: { FitAddon: FakeFitAddon } },
    queueTermInput() {}, bcall: async () => ({ resized: true }), terminalControlCode: () => '', clearTerminalModifierButtons() {},
    requestAnimationFrame: fn => fn(), console: { warn() {} }
  };
  vm.createContext(ctx);
  vm.runInContext(extract('async function mountXterm(t)', 'async function refreshTerms()'), ctx);
  assert.equal(await ctx.mountXterm({ id: 't1', pty: true }), true);
  assert.equal(T.xterms.has('t1'), true);
  assert.equal(children.length, 1);
  assert.equal(restored, 'boot\r\n');
  assert.equal(T.text.t1, '');
  assert.equal(T.fallbackAltScreen.has('t1'), false);
  assert.ok(fitted >= 1);
  assert.ok(focused >= 1);
  assert.equal(typeof termEvents.data, 'function');
  assert.equal(typeof termEvents.key, 'function');
  assert.equal(typeof termEvents.resize, 'function');
});

test('xterm initialization failure cleanly falls back instead of breaking PTY session startup', async () => {
  const T = { active: 't1', xterms: new Map(), text: {}, fallbackAltScreen: new Set(), fallbackControlCarry: new Map(), extraModifiers: {} };
  const children = [];
  const host = { appendChild(node) { node.parentNode = this; children.push(node); }, removeChild(node) { children.splice(children.indexOf(node), 1); node.parentNode = null; } };
  const mount = { dataset: {}, style: {}, parentNode: null };
  class BrokenTerminal { constructor() { throw new Error('renderer init failed'); } }
  const ctx = {
    T, loadXtermAssets: async () => true, $: id => id === 'termXterm' ? host : null,
    document: { createElement: () => mount }, window: { Terminal: BrokenTerminal, FitAddon: { FitAddon: function FitAddon() {} } },
    queueTermInput() {}, bcall: async () => ({}), terminalControlCode: () => '', clearTerminalModifierButtons() {},
    requestAnimationFrame: fn => fn(), console: { warn() {} }
  };
  vm.createContext(ctx);
  vm.runInContext(extract('async function mountXterm(t)', 'async function refreshTerms()'), ctx);
  assert.equal(await ctx.mountXterm({ id: 't1', pty: true }), false);
  assert.equal(T.xterms.has('t1'), false);
  assert.equal(children.length, 0, 'partially created DOM must be removed');
  assert.match(T.text.t1, /Terminal renderer unavailable: renderer init failed/);
});

test('Android xterm assets load from APK assets even when the selected bridge is remote', async () => {
  const loader = extract('async function loadXtermAssets()', '// 3.11: terminal input');
  const state = { xtermLoading: null, xtermCssLoading: null };
  const window = { CodeSpaceNative: {} };
  const scripts = [], styles = [];
  const document = {
    head: { appendChild(element) {
      if (element.tagName === 'link') {
        styles.push(element);
        queueMicrotask(() => element.onload());
      } else if (element.tagName === 'script') {
        scripts.push(element);
        if (element.src.endsWith('/xterm.js')) window.Terminal = function Terminal() {};
        if (element.src.endsWith('/addon-fit.js')) window.FitAddon = { FitAddon: function FitAddon() {} };
        queueMicrotask(() => element.onload());
      }
    } },
    querySelector() { return styles[0] || null; },
    createElement(tag) { return { tagName: tag, dataset: {}, remove() { this.removed = true; } }; }
  };
  const ctx = {
    T: state, window, document, location: { protocol: 'file:' }, L: { bridgeUrl: 'https://remote.example/bridge' },
    console: { warn() {} }, Promise, queueMicrotask
  };
  vm.createContext(ctx);
  vm.runInContext(loader, ctx);
  assert.equal(await ctx.loadXtermAssets(), true);
  assert.equal(styles.length, 1, 'stylesheet must be loaded before terminal scripts');
  assert.equal(styles[0].href, 'file:///android_asset/codespace-web/vendor/xterm.css');
  assert.deepEqual(scripts.map(x => x.src), [
    'file:///android_asset/codespace-web/vendor/xterm.js',
    'file:///android_asset/codespace-web/vendor/addon-fit.js'
  ]);
  assert.equal(typeof window.Terminal, 'function');
  assert.equal(typeof window.FitAddon.FitAddon, 'function');
});

test('failed xterm script load is retryable and does not keep a failed promise cached', async () => {
  const loader = extract('async function loadXtermAssets()', '// 3.11: terminal input');
  const state = { xtermLoading: null, xtermCssLoading: null };
  const window = {};
  let failFirst = true;
  const scripts = [], styles = [];
  const document = {
    head: { appendChild(element) {
      if (element.tagName === 'link') {
        styles.push(element);
        queueMicrotask(() => element.onload());
      } else if (element.tagName === 'script') {
        scripts.push(element);
        if (element.src.endsWith('/xterm.js') && failFirst) {
          failFirst = false;
          queueMicrotask(() => element.onerror());
        } else {
          if (element.src.endsWith('/xterm.js')) window.Terminal = function Terminal() {};
          if (element.src.endsWith('/addon-fit.js')) window.FitAddon = { FitAddon: function FitAddon() {} };
          queueMicrotask(() => element.onload());
        }
      }
    } },
    querySelector() { return styles[0] || null; },
    createElement(tag) { return { tagName: tag, dataset: {}, remove() { this.removed = true; } }; }
  };
  const ctx = {
    T: state, window, document, location: { protocol: 'https:' }, L: { bridgeUrl: 'https://bridge.example' },
    console: { warn() {} }, Promise, queueMicrotask
  };
  vm.createContext(ctx);
  vm.runInContext(loader, ctx);
  assert.equal(await ctx.loadXtermAssets(), false);
  assert.equal(state.xtermLoading, null, 'failed promise must be cleared');
  assert.equal(await ctx.loadXtermAssets(), true);
  assert.equal(typeof window.Terminal, 'function');
  assert.equal(typeof window.FitAddon.FitAddon, 'function');
  assert.equal(scripts.filter(x => x.src.endsWith('/xterm.js')).length, 2);
  assert.equal(scripts.filter(x => x.src.endsWith('/addon-fit.js')).length, 1);
  assert.equal(styles.length, 1, 'successfully loaded stylesheet should be reused');
});
