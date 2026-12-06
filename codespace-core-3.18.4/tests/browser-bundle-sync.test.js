'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const repo = path.resolve(__dirname, '..', '..');
const core = path.join(repo, 'codespace-core-3.18.4');
const sourceDir = path.join(core, 'src-js');
const androidDir = path.join(repo, 'app/src/main/assets/codespace-web/js');
const desktopDir = path.join(core, 'js');
const manifest = JSON.parse(fs.readFileSync(path.join(sourceDir, 'manifest.json'), 'utf8'));

test('source manifest lists every numbered runtime module in order', () => {
  const declared = manifest.core.filter(name => /^\d{2}-.*\.js$/.test(name));
  const present = fs.readdirSync(sourceDir).filter(name => /^\d{2}-.*\.js$/.test(name) && name !== manifest.pwa).sort();
  assert.deepEqual(declared, present);
  assert.equal(manifest.pwa, '99-pwa-install.js');
  assert.ok(manifest.core.includes('uwb-connector.js'));
});

test('Android runtime module copies and UWB dynamic-import targets match canonical source', () => {
  for (const name of [...manifest.core, manifest.pwa]) {
    assert.equal(fs.readFileSync(path.join(androidDir, name), 'utf8'), fs.readFileSync(path.join(sourceDir, name), 'utf8'), `${name} Android asset is stale`);
  }
  const canonicalUwb = fs.readFileSync(path.join(sourceDir, 'uwb-connector.js'), 'utf8');
  assert.equal(fs.readFileSync(path.join(androidDir, 'uwb-connector.js'), 'utf8'), canonicalUwb);
  assert.equal(fs.readFileSync(path.join(desktopDir, 'uwb-connector.js'), 'utf8'), canonicalUwb);
});

test('desktop and Android generated bundles are byte-identical', () => {
  assert.equal(fs.readFileSync(path.join(desktopDir, 'app.js'), 'utf8'), fs.readFileSync(path.join(androidDir, 'app.js'), 'utf8'));
});


test('desktop and Android pages load the classic UWB connector before the main app bundle', () => {
  for (const page of [path.join(core, 'my-chat-agent-v3.html'), path.join(repo, 'app/src/main/assets/codespace-web/index.html')]) {
    const html = fs.readFileSync(page, 'utf8');
    const connector = html.indexOf('<script src="js/uwb-connector.js"></script>');
    const app = html.indexOf('<script src="js/app.js"></script>');
    assert.ok(connector >= 0 && app > connector, `${path.basename(page)} must preload UWB before app.js`);
  }
});
