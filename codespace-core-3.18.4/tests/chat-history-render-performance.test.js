'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const coreRoot = path.join(__dirname, '..');
const sourcePath = path.join(coreRoot, 'src-js', '06-chat-render.js');
const source = fs.readFileSync(sourcePath, 'utf8');

function functionBody(name) {
  const start = source.indexOf(`function ${name}(`);
  assert.notEqual(start, -1, `${name} exists`);
  const open = source.indexOf('{', start);
  let depth = 0;
  let quote = null;
  let escaped = false;
  for (let i = open; i < source.length; i++) {
    const ch = source[i];
    if (quote) {
      if (escaped) escaped = false;
      else if (ch === '\\') escaped = true;
      else if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'" || ch === '`') { quote = ch; continue; }
    if (ch === '{') depth++;
    else if (ch === '}' && --depth === 0) return source.slice(start, i + 1);
  }
  throw new Error(`Unclosed function ${name}`);
}

test('history reconstruction uses a detached DocumentFragment and commits once', () => {
  const body = functionBody('renderHistory');
  assert.match(body, /document\.createDocumentFragment\(\)/);
  assert.match(body, /chatHistoryRenderRoot\s*=\s*fragment/);
  assert.match(body, /chatHistoryRenderRoot\s*=\s*null;\s*chat\.appendChild\(fragment\)/);
  assert.match(functionBody('ensureTurn'), /\(chatHistoryRenderRoot\s*\|\|\s*chat\)\.appendChild\(ui\.turn\)/);
});

test('historical messages do not schedule per-message auto-scroll work', () => {
  const body = functionBody('appendItem');
  assert.match(body, /!chatHistoryRenderRoot\s*&&\s*\(m\.role\s*===\s*'user'/);
});

test('chat-attached images defer decode and off-screen loading', () => {
  assert.match(source, /img\.loading\s*=\s*'lazy';\s*img\.decoding\s*=\s*'async';\s*img\.src\s*=\s*im\.dataUrl/);
  assert.match(source, /im\.loading\s*=\s*'lazy';\s*im\.decoding\s*=\s*'async';\s*im\.src\s*=\s*tm\.image/);
});


test('desktop and Android generated bundles contain the optimized renderer', () => {
  const projectRoot = path.join(coreRoot, '..');
  const bundles = [
    path.join(coreRoot, 'js', 'app.js'),
    path.join(projectRoot, 'app', 'src', 'main', 'assets', 'codespace-web', 'js', 'app.js')
  ];
  for (const bundlePath of bundles) {
    const bundle = fs.readFileSync(bundlePath, 'utf8');
    assert.match(bundle, /chatHistoryRenderRoot/);
    assert.match(bundle, /img\.loading\s*=\s*'lazy'/);
    assert.match(bundle, /img\.decoding\s*=\s*'async'/);
  }
});
