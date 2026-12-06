'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const root = path.resolve(__dirname, '..', '..');
const source = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/17-terminal.js'), 'utf8');
const start = source.indexOf('const stripAnsi =');
const end = source.indexOf('function appendTermOutput(', start);
assert.ok(start >= 0 && end > start);
function create() {
  const T = { active: 't1', text: {}, fallbackAltScreen: new Set(), fallbackControlCarry: new Map(), renderedTermId: null, renderedNode: null };
  const out = { textContent: '' };
  function $(id) { return id === 'termOut' ? out : null; }
  const ctx = { T, $, String };
  vm.createContext(ctx);
  vm.runInContext(source.slice(start, end), ctx);
  return { T, out, ctx };
}
test('plain fallback suppresses full-screen alternate-buffer redraws without leaking box frames', () => {
  const { T, out, ctx } = create();
  assert.equal(ctx.filterFallbackTerminalOutput('t1', 'normal output\n'), 'normal output\n');
  const entered = ctx.filterFallbackTerminalOutput('t1', '\x1b[?1049h\x1b[2J\x1b[H┌────┐\n│ TUI│\n');
  assert.match(entered, /Full-screen terminal interface hidden/);
  assert.doesNotMatch(entered, /┌|────|TUI/);
  assert.equal(T.fallbackAltScreen.has('t1'), true);
  assert.equal(out.textContent, '');
  assert.equal(ctx.filterFallbackTerminalOutput('t1', '\x1b[H┌new frame┐\n'), '');
  const exited = ctx.filterFallbackTerminalOutput('t1', '\x1b[?1049lready\n');
  assert.match(exited, /Full-screen terminal interface closed/);
  assert.match(exited, /ready/);
  assert.equal(T.fallbackAltScreen.has('t1'), false);
});
test('plain fallback keeps ordinary command output while removing border glyphs', () => {
  const { ctx } = create();
  assert.equal(ctx.filterFallbackTerminalOutput('t1', '┌──┐\n│ok│\n└──┘\n'), 'ok\n');
});

test('plain fallback detects alternate-screen markers split across PTY reads', () => {
  const { T, ctx } = create();
  assert.equal(ctx.filterFallbackTerminalOutput('t1', '\x1b[?104'), '');
  assert.equal(T.fallbackControlCarry.get('t1'), '\x1b[?104');
  const entered = ctx.filterFallbackTerminalOutput('t1', '9hframe\n');
  assert.match(entered, /Full-screen terminal interface hidden/);
  assert.doesNotMatch(entered, /frame/);
  assert.equal(T.fallbackAltScreen.has('t1'), true);
});
