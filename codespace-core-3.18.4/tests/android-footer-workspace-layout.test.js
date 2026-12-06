'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const html = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/index.html'), 'utf8');
const css = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/css/09-workspace.css'), 'utf8');
const js = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/19-activitybar-composer.js'), 'utf8');

function idPosition(id) {
  const i = html.indexOf(`id="${id}"`);
  assert.notEqual(i, -1, `missing #${id}`);
  return i;
}

test('Android footer orders Bridge then workspace panels and preserves existing status items', () => {
  const ordered = ['sbBridge', 'sbWorkspace', 'sbProvider', 'sbExtensions', 'sbTools', 'sbConnections', 'sbGit', 'sbTerm', 'sbModel', 'sbCost', 'sbCtx'];
  const positions = ordered.map(idPosition);
  assert.deepEqual(positions, [...positions].sort((a, b) => a - b));
});

test('footer shortcuts open their panels and the active shortcut closes the panel on second tap', () => {
  for (const [id, view] of [['sbWorkspace', 'explorer'], ['sbProvider', 'models'], ['sbExtensions', 'ext'], ['sbTools', 'tools'], ['sbConnections', 'conn']]) {
    assert.ok(html.includes(`id="${id}"`), `missing footer shortcut ${id}`);
    assert.ok(js.includes(`$('${id}').onclick = () =>`), `${id} has no click handler`);
    if (id !== 'sbWorkspace') assert.ok(js.includes(`showView('${view}')`), `${id} does not open ${view}`);
  }
  assert.match(js, /if \(curView === v && !app\.classList\.contains\('nosidebar'\)\) app\.classList\.add\('nosidebar'\)/);
  assert.match(js, /button\.setAttribute\('aria-pressed', String\(on\)\)/);
});

test('all sidebar view headers receive an explicit close button wired to the same toggle', () => {
  assert.match(js, /document\.querySelectorAll\('#side \.view > \.vh'\)/);
  assert.match(js, /close\.className = 'btn sm view-close'/);
  assert.match(js, /close\.addEventListener\('click', \(\) => \{ if \(curView === key && !\$\('app'\)\.classList\.contains\('nosidebar'\)\) showView\(key\); \}\)/);
});

test('chat is the default workspace and the composer remains inside the persistent workspace on all tabs', () => {
  assert.ok(html.includes('id="wsbar"'));
  assert.ok(html.includes('id="chatPane"'));
  assert.ok(html.includes('id="chat"'));
  assert.ok(html.includes('id="work"'));
  assert.ok(html.includes('id="termPanel"'));
  assert.ok(html.includes('id="composer"'));
  assert.ok(idPosition('chatPane') < idPosition('wsbar'));
  assert.ok(idPosition('wsbar') < idPosition('chat'));
  assert.ok(idPosition('chat') < idPosition('work'));
  assert.ok(idPosition('work') < idPosition('termPanel'));
  assert.ok(idPosition('termPanel') < idPosition('composer'));
  assert.match(css, /#chatPane\{display:flex/);
  assert.match(css, /#chat\{flex:1 1 0/);
  assert.match(css, /#composer/);
});

test('Android workspace removes the old stacked titlebar and tool dock while keeping folder explorer controls', () => {
  assert.ok(!html.includes('id="titlebar"'));
  assert.ok(!html.includes('id="chatToolDock"'));
  assert.ok(html.includes('id="expOpen"'));
  assert.ok(html.includes('id="tbBridge"'));
});
