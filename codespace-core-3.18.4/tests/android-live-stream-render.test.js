'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const sourcePath = path.join(__dirname, '..', 'src-js', '06-chat-render.js');
const source = fs.readFileSync(sourcePath, 'utf8');
const start = source.indexOf('function liveBegin(');
const end = source.indexOf('\nfunction kindOf(', start);
assert.ok(start >= 0 && end > start, 'liveBegin source should be present');
const liveBeginSource = source.slice(start, end);

class FakeElement {
  constructor(tag) { this.tagName = tag; this.children = []; this.parentNode = null; this.className = ''; this.innerHTML = ''; this.attributes = {}; }
  appendChild(child) { if (child.parentNode) child.parentNode.removeChild(child); this.children.push(child); child.parentNode = this; return child; }
  removeChild(child) { const i = this.children.indexOf(child); if (i >= 0) this.children.splice(i, 1); child.parentNode = null; return child; }
  setAttribute(name, value) { this.attributes[name] = value; }
}

function harness() {
  let now = 1000, nextTimer = 1, timers = new Map(), pinned = 0;
  const turn = new FakeElement('div');
  class FakeDate extends Date { static now() { return now; } }
  const context = {
    Date: FakeDate,
    document: { createElement: tag => new FakeElement(tag) },
    setTimeout(fn, delay) { const id = nextTimer++; timers.set(id, { fn, due: now + delay }); return id; },
    clearTimeout(id) { timers.delete(id); },
    ensureTurn: () => turn,
    esc: value => String(value).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'),
    md: value => '<rendered>' + value + '</rendered>',
    splitThink(value) { const text = String(value || '').replace(/<think>[\s\S]*?(<\/think>|$)/gi, '').trim(); return { text }; },
    stripInternalContextDump(value) { const text = String(value || ''); const i = text.indexOf('[PRIVATE CONTEXT]'); return (i < 0 ? text : text.slice(0, i)).trim(); },
    chatHistoryRenderRoot: null,
    chatAutoFollowActiveTurn: true,
    chatIsNearBottom: () => true,
    pinChatToLatest: () => { pinned++; }
  };
  const liveBegin = vm.runInNewContext('(' + liveBeginSource + ')', context);
  function advance(ms) {
    now += ms;
    let due;
    do {
      due = [...timers.entries()].filter(([, timer]) => timer.due <= now).sort((a, b) => a[1].due - b[1].due)[0];
      if (due) { timers.delete(due[0]); due[1].fn(); }
    } while (due);
  }
  return { liveBegin, turn, advance, timers, get now() { return now; }, get pinned() { return pinned; } };
}

test('first user-facing chunk renders immediately and private/reasoning text is excluded', () => {
  const h = harness();
  const live = h.liveBegin('Explain the result', 'test-model');
  live.update({ text: 'Visible answer<think>private reasoning</think> [PRIVATE CONTEXT]hidden' , reasoning: 'never render me' });
  assert.equal(h.turn.children.length, 1);
  const preview = h.turn.children[0];
  assert.match(preview.className, /live-stream/);
  const body = preview.children[1];
  assert.match(body.children[0].innerHTML, /test-model/);
  assert.equal(body.children[1].innerHTML, '<rendered>Visible answer</rendered>');
  assert.ok(h.pinned > 0);
  live.end();
  assert.equal(h.turn.children.length, 0, 'provisional preview is removed before final message commit');
});

test('subsequent stream updates are coalesced to at most 25 paints per second', () => {
  const h = harness();
  const live = h.liveBegin('prompt', 'model');
  live.update({ text: 'A' });
  const preview = h.turn.children[0];
  const content = preview.children[1].children[1];
  assert.equal(content.innerHTML, '<rendered>A</rendered>');
  h.advance(10);
  live.update({ text: 'AB' });
  live.update({ text: 'ABC' });
  assert.equal(content.innerHTML, '<rendered>A</rendered>', 'updates inside the 40ms window are deferred');
  assert.equal(h.timers.size, 1, 'only one paint timer is pending');
  h.advance(30);
  assert.equal(content.innerHTML, '<rendered>ABC</rendered>', 'latest accumulated text is painted at the next frame');
  live.end();
  assert.equal(h.timers.size, 0);
});

test('empty/reset updates and end clean up provisional DOM and pending timers', () => {
  const h = harness();
  const live = h.liveBegin('prompt', 'model');
  live.update({ text: 'partial' });
  h.advance(10);
  live.update({ text: 'partial-more' });
  assert.equal(h.timers.size, 1);
  live.update({ text: '' });
  assert.equal(h.turn.children.length, 0);
  assert.equal(h.timers.size, 0);
  live.update({ text: 'new attempt' });
  assert.equal(h.turn.children.length, 1);
  live.end();
  assert.equal(h.turn.children.length, 0);
  assert.equal(h.timers.size, 0);
});
