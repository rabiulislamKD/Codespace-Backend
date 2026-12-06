const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const core = path.join(root, 'codespace-core-3.18.4');
const assets = path.join(root, 'app', 'src', 'main', 'assets', 'codespace-web');

test('Android package preserves the CodeSpace 3.18.4 HTML shell with native UI adaptations', () => {
  const coreHtml = fs.readFileSync(path.join(core, 'my-chat-agent-v3.html'), 'utf8');
  const androidHtml = fs.readFileSync(path.join(assets, 'index.html'), 'utf8');
  // Keep the shared application shell and feature surface. Android intentionally adds
  // native-only controls (Open folder, browser minimize/fullscreen, sandbox selector,
  // explicit browser attach button). The address/navigation row is kept in the DOM so
  // users can type a URL; the native WebView is bounded strictly below it.
  // Phase 27: Android replaced the stacked title bar / tool dock with one menu row + a tab strip (id="wsbar").
  assert.ok(coreHtml.includes('id="titlebar"'), 'desktop shell retains id="titlebar"');
  assert.ok(androidHtml.includes('id="wsbar"') && !androidHtml.includes('id="titlebar"') && !androidHtml.includes('id="chatToolDock"'), 'Android shell uses the compact tab strip');
  for (const marker of ['id="side"', 'id="tree"', 'id="chatPane"', 'id="composer"', 'id="provQuick"']) {
    assert.ok(coreHtml.includes(marker), `desktop shell retains ${marker}`);
    assert.ok(androidHtml.includes(marker), `Android shell retains ${marker}`);
  }
  for (const marker of ['id="expOpen"', 'id="ctxImportBtn"', 'id="ctxReviewDlg"', 'id="sandboxSel"', 'id="bAddr"', 'id="bGo"', 'id="bAttach"', 'id="bSecureIcon"']) {
    assert.ok(androidHtml.includes(marker), `Android shell adds ${marker}`);
  }
});

test('Android bundle retains the core CodeSpace feature surface with explicit native adaptations', () => {
  const coreBundle = fs.readFileSync(path.join(core, 'js', 'app.js'), 'utf8');
  const androidBundle = fs.readFileSync(path.join(assets, 'js', 'app.js'), 'utf8');
  // The Android bundle intentionally diverges only where native Local adapters/UI are needed.
  // Verify the major original feature entry points still exist in both bundles without asking
  // assert.deepEqual to print hundreds of kilobytes of source when a native-only patch is added.
  const featureMarkers = [
    'function toolDefs()', 'function renderProviders()',
    'function drawGit()', 'function runJs('
  ];
  for (const marker of featureMarkers) {
    assert.ok(coreBundle.includes(marker), `desktop core retains ${marker}`);
    assert.ok(androidBundle.includes(marker), `Android bundle retains ${marker}`);
  }
  assert.match(androidBundle, /gitRemoteSync\('fetch'\)/);
  assert.match(androidBundle, /gitRemoteSync\('pull'\)/);
  assert.match(androidBundle, /gitRemoteSync\('push'\)/);
});

test('Android source package retains all modular CodeSpace client feature sources', () => {
  const source = path.join(core, 'src-js');
  const files = fs.readdirSync(source).filter(name => /^\d{2}-.+\.js$/.test(name));
  const manifest = JSON.parse(fs.readFileSync(path.join(source, 'manifest.json'), 'utf8'));
  const declared = new Set([...manifest.core.filter(name => /^\d{2}-.+\.js$/.test(name)), manifest.pwa]);
  assert.equal(files.length, declared.size, 'numbered module inventory must match the declared manifest');
  for (const file of declared) assert.ok(files.includes(file), `${file} is declared and present`);
  assert.ok(files.includes('24-lsp-workspace-edits.js'), 'transactional LSP workspace-edit engine is included');
  assert.ok(files.includes('31-workspace-shell.js'), 'persistent chat workspace module is included');
  assert.ok(files.includes('25-editor-debugger.js'), 'editor-integrated Android Local debugger module is included');
  assert.ok(files.includes('26-node-packages.js'), 'Android Local Node package manager module is included');
  assert.ok(files.includes('27-python-packages.js'), 'Android Local Python package manager module is included');
  assert.ok(files.includes('28-language-servers.js'), 'Android Local language-server setup module is included');
  assert.ok(files.includes('30-antigem-phase12-engine.js'), 'headless Phase 12 autonomous repair module is included');
  for (const file of files) assert.ok(fs.statSync(path.join(source, file)).size > 0, `${file} is present`);
});

test('workspace terminal activity polling skips background WebViews without stopping native sessions', () => {
  const source = fs.readFileSync(path.join(core, 'src-js', '31-workspace-shell.js'), 'utf8');
  assert.match(source, /if \(document\.hidden \|\| !tabs\.some\(t => t\.id === 'term'\)\) return;/);
  assert.match(source, /The terminal process keeps running natively/);
});

test('Android parity ledger clearly distinguishes UI preservation from Local runtime parity', () => {
  const ledger = fs.readFileSync(path.join(root, 'ANDROID-FEATURE-PARITY-3.18.4.md'), 'utf8');
  assert.match(ledger, /not a claim that every feature already executes in Android Local mode/i);
  assert.match(ledger, /acceptance rule for full feature parity/i);
  assert.match(ledger, /must fail explicitly as unsupported/i);
});
