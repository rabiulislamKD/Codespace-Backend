'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const root = __dirname;
const modulePath = path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const moduleText = fs.readFileSync(modulePath, 'utf8');
const bundle = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/js/app.js'), 'utf8');
const androidBundle = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const androidFragment = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/24-vscode-marketplace.js'), 'utf8');
const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const manager = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidVscodeExtensionManager.kt'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/03-bridge-client.js'), 'utf8');
const tools = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/08-tools.js'), 'utf8');
const dispatch = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/09-browser-bridge.js'), 'utf8');
const checks = [
  ['Marketplace cards expose an AI Clone & Install action', /vscodeMktButton\('AI Clone & Install'/.test(moduleText)],
  ['AI request includes exact extension identity and version metadata', /id: String\(item\.id/.test(moduleText) && /version: String\(item\.version/.test(moduleText)],
  ['AI request explicitly invokes the Android extension-manager tool', /Use the ext_vscode_manager tool now/.test(moduleText) && /operation="install"/.test(moduleText)],
  ['AI instructions clearly disclose that GitHub fallback is not yet implemented', /GitHub source\/release fallback/.test(moduleText) && /not yet implement/.test(moduleText)],
  ['AI instructions require approval, checksum verification and honest result reporting', /SHA-256 integrity result/.test(moduleText) && /Never bypass or auto-approve/.test(moduleText) && /Do not claim full VS Code API parity/.test(moduleText)],
  ['Button uses the existing composer send pipeline', /Promise\.resolve\(send\(\)\)/.test(moduleText) && /input\.dispatchEvent\(new Event\('input'/.test(moduleText)],
  ['AI tool definition is exposed on Android with constrained operations', /name: 'ext_vscode_manager'/.test(tools) && /androidExtensionHost/.test(tools) && /operation: \{ type: 'string', enum: \['search', 'install', 'list', 'activate', 'test', 'uninstall'\]/.test(tools)],
  ['AI tool dispatch calls the real Marketplace manager implementation', /call\.name === 'ext_vscode_manager'/.test(dispatch) && /vscodeAiManageExtension\(a, sig\)/.test(dispatch)],
  ['Android bridge routes Marketplace actions to the device even in remote AI modes', /CS_DEVICE_EXTENSION_EP/.test(bridge) && /csDeviceCap\('extensions'\)/.test(bridge) && /activate\|asset\|test/.test(bridge)],
  ['Android native manager limits registry traffic to the Open VSX HTTPS origin', /API_BASE = "https:\/\/open-vsx\.org\/api"/.test(manager) && /requestTrustedOpenVsx/.test(manager)],
  ['Android HTTPS request pins TCP sockets to DNS-validated public IPs while retaining TLS hostname checks', /AndroidNetworkGuard\.requirePublicHost\(current\.host\)/.test(manager) && /openConnection\(Proxy\.NO_PROXY\)/.test(manager) && /PinnedOpenVsxSocketFactory/.test(manager) && /delegate\.createSocket\(raw, expectedHost, port, true\)/.test(manager)],
  ['Registry SHA-256 is mandatory and rechecked before installation', /if \(downloadUrl\.isBlank\(\) \|\| sha256Url\.isBlank\(\)\) return null/.test(manager) && /checksumVerified/.test(manager) && /Cached VSIX changed after Marketplace validation/.test(manager)],
  ['Runtime npm dependencies and extension-to-extension dependencies are rejected on Android Web host', /extensionDependencies/.test(manager) && /optJSONObject\(\"dependencies\"\)/.test(manager)],
  ['Installed extension storage and Marketplace candidate cache have explicit bounded quotas', /MAX_INSTALLED_EXTENSIONS = 24/.test(manager) && /MAX_INSTALLED_BYTES = 256L/.test(manager) && /MAX_CACHED_CANDIDATES = 24/.test(manager) && /MAX_CACHED_CANDIDATE_BYTES = 120L/.test(manager)],
  ['Already-installed extension identity is validated before a new-install quota is enforced', /if \(existingIsValid\) \{[\s\S]*?alreadyInstalled/.test(manager) && /existingIsValid[\s\S]*?MAX_INSTALLED_EXTENSIONS/.test(manager)],
  ['Candidate cache quota accounting captures size before deletion and install lifecycle is synchronized', /val removedBytes = file\.length\(\)\s+if \(file\.delete\(\)\) \{\s+totalBytes -= removedBytes/.test(manager) && /@Synchronized\s+fun install/.test(manager) && /INSTALLING_KEY_PATTERN/.test(manager)],
  ['Open VSX namespace flag is not represented as cryptographic publisher signature verification', /publisherSignatureVerified\", false/.test(manager) && /publisherSignatureVerified: item\.publisherSignatureVerified === true/.test(moduleText) && /not proof of a publisher digital signature/.test(moduleText)],
  ['VSIX package identity, VS Code engine and Web entry point are revalidated', /packageJson\.optString\("publisher"\)/.test(manager) && /engineCompatible\(engines\)/.test(manager) && /webCodeLooksCompatible\(code\)/.test(manager)],
  ['VSIX extraction rejects path traversal and enforces archive size/file bounds', /MAX_FILES = 5000/.test(manager) && /MAX_TOTAL_UNCOMPRESSED/.test(manager) && /Unsafe VSIX entry path/.test(manager) && /entry CRC checksum mismatch/.test(manager)],
  ['Extension code is not executed while installing and assets are hash-checked before worker load', /code has not run/.test(manager) && /browserSha256/.test(manager) && /Installed extension entry changed after package validation/.test(manager)],
  ['Node-only and desktop extensions are not reported as Android-compatible', /browserRaw\.isBlank\(\)/.test(manager) && /"hostType", "web"/.test(manager)],
  ['Native search, install, activation, command-test and uninstall routes have distinct approvals', /"\/ext\/marketplace\/search"/.test(kotlin) && /"\/ext\/marketplace\/install"/.test(kotlin) && /"\/ext\/marketplace\/activate"/.test(kotlin) && /"\/ext\/marketplace\/test"/.test(kotlin) && /"\/ext\/marketplace\/uninstall"/.test(kotlin)],
  ['Extension actions always prompt explicitly even when the global permission mode is Allow all', /requestExtensionApproval\(/.test(kotlin) && /requestExtensionApproval\(\"Search VS Code extensions/.test(kotlin) && /requestExtensionApproval\(\"Run VS Code extension/.test(kotlin) && /This confirmation is always required for extension actions/.test(kotlin) && !/prefs\.getString\(\"uwb_perm_mode/.test(kotlin.slice(kotlin.indexOf('private fun requestExtensionApproval'), kotlin.indexOf('private fun requestLocalApproval')))],
  ['Installed extensions do not auto-activate when the page is opened', !/if \(!vscodeHosts\.has\(ext\.key\)\) \{ if \(ext\.hostType === 'node'\)/.test(moduleText) && /vscodeMktButton\('Activate'/.test(moduleText)],
  ['Android commands require a dedicated per-command approval before execution', /bcall\('\/ext\/marketplace\/test'/.test(moduleText)],
  ['Failed worker activation cleans up the failed host', /activationError.*vscodeHostStop\(ext\.key\)/.test(moduleText)],
  ['Generated desktop and Android bundles contain the AI tool and activation flow', /ext_vscode_manager/.test(bundle) && /ext_vscode_manager/.test(androidBundle) && /Activate/.test(androidBundle)],
  ['Android source fragment exactly mirrors the canonical Marketplace module', moduleText === androidFragment],
  ['Android app version is incremented to v51.27', /versionCode 31897/.test(gradle) && /versionName '3\.19\.1-android-v51\.27'/.test(gradle)]
];
for (const [name, ok] of checks) { console.log((ok ? 'PASS ' : 'FAIL ') + name); if (!ok) process.exitCode = 1; }

// Exercise the actual Marketplace card render + click handler with a minimal DOM harness.
class FakeElement {
  constructor(tag) { this.tagName = tag; this.children = []; this.listeners = {}; this.style = {}; this.dataset = {}; this.className = ''; this.textContent = ''; this.disabled = false; }
  append(...items) { this.children.push(...items); }
  appendChild(item) { this.children.push(item); return item; }
  replaceChildren(...items) { this.children = [...items]; }
  addEventListener(name, fn) { this.listeners[name] = fn; }
  setAttribute() {}
}
const resultsBox = new FakeElement('div');
const input = { value: '', focusCalled: false, dispatched: false, focus() { this.focusCalled = true; }, dispatchEvent() { this.dispatched = true; } };
let sentText = '';
const context = {
  document: { createElement: tag => new FakeElement(tag) },
  Event: class Event { constructor(type, options) { this.type = type; this.options = options; } },
  $: id => id === 'extMktResults' ? resultsBox : id === 'input' ? input : null,
  send: async () => { sentText = input.value; },
  vscodeMktStatus: () => {}
};
vm.createContext(context);
const start = moduleText.indexOf('function vscodeMktButton(');
const end = moduleText.indexOf('\nasync function vscodeMarketplaceSearch', start);
assert.ok(start >= 0 && end > start, 'marketplace render functions are extractable');
vm.runInContext(moduleText.slice(start, end), context);
context.vscodeMktRender([{ id: 'sample.publisher-ext', publisher: 'sample', displayName: 'Publisher Extension', version: '2.4.1', compatibilityLabel: 'Web compatible', hostType: 'web', apiVersion: '1.90.0', candidateKey: 'abc123' }]);
const card = resultsBox.children[0];
const actionGroup = card.children[2];
const aiButton = actionGroup.children[1];
assert.equal(aiButton.textContent, 'AI Clone & Install');
Promise.resolve(aiButton.listeners.click()).then(async () => {
  assert.match(sentText, /sample\.publisher-ext/);
  assert.match(sentText, /2\.4\.1/);
  assert.match(sentText, /ext_vscode_manager/);
  assert.match(sentText, /does not yet implement GitHub source\/release fallback/);
  assert.match(sentText, /Do not claim full VS Code API parity/);
  assert.equal(input.focusCalled, true);
  assert.equal(input.dispatched, true);
  console.log('PASS rendered Marketplace AI button sends selected extension metadata through chat composer');

  const managerStart = moduleText.indexOf('async function vscodeAiManageExtension(');
  const managerEnd = moduleText.indexOf('\nconst vscodeWebviewMessageCursor', managerStart);
  assert.ok(managerStart >= 0 && managerEnd > managerStart, 'AI manager workflow is extractable');
  const extension = { key: 'a'.repeat(24), id: 'sample.publisher-ext', version: '2.4.1', commands: [{ command: 'sample.publisher-ext.hello', title: 'Hello' }] };
  let calls = [], commandFails = false, activationFails = false;
  const managerContext = {
    L: { bridgeUrl: 'codespace-native://local', deviceCapabilities: { extensions: true } },
    bcall: async (route, body) => {
      calls.push({ route, body });
      if (route.endsWith('/search')) return { items: [{ id: extension.id, version: extension.version }] };
      if (route.endsWith('/install')) return { ok: true, id: extension.id, version: extension.version, key: extension.key, checksumVerified: true };
      if (route.endsWith('/installed')) return { items: [extension] };
      if (route.endsWith('/uninstall')) return { ok: true, removed: true };
      if (route.endsWith('/test')) return { ok: true, approved: true };
      throw new Error('Unexpected extension route: ' + route);
    },
    vscodeLoadInstalled: async () => {},
    vscodeHostStart: async () => { if (activationFails) throw new Error('activation denied'); return { ready: true, commands: new Set(['sample.publisher-ext.hello']) }; },
    vscodeRunCommand: async () => { calls.push({ route: '/ext/marketplace/test-command' }); if (commandFails) throw new Error('command test denied'); return 'smoke-pass'; },
    vscodeHostStop: async () => {}
  };
  vm.createContext(managerContext);
  vm.runInContext(moduleText.slice(managerStart, managerEnd), managerContext);
  let result = await managerContext.vscodeAiManageExtension({ operation: 'install', id: extension.id, version: extension.version });
  let parsed = JSON.parse(result.text);
  assert.equal(parsed.installed, true);
  assert.equal(parsed.activated, true);
  assert.equal(parsed.tested, true);
  assert.equal(parsed.checksumVerified, true);
  assert.ok(calls.some(x => x.route.endsWith('/search')) && calls.some(x => x.route.endsWith('/install')) && calls.some(x => x.route.endsWith('/test-command')));
  console.log('PASS AI manager install workflow checks exact version, install state, activation and a declared-command smoke test');

  calls = []; commandFails = true; activationFails = false;
  result = await managerContext.vscodeAiManageExtension({ operation: 'install', id: extension.id, version: extension.version });
  parsed = JSON.parse(result.text);
  assert.equal(parsed.installed, true);
  assert.equal(parsed.activated, true);
  assert.equal(parsed.tested, false);
  assert.match(parsed.testError, /command test denied/);
  console.log('PASS AI manager reports command-test failure without misreporting a successful activation');

  calls = []; commandFails = false; activationFails = true;
  result = await managerContext.vscodeAiManageExtension({ operation: 'install', id: extension.id, version: extension.version });
  parsed = JSON.parse(result.text);
  assert.equal(parsed.installed, true);
  assert.equal(parsed.activated, false);
  assert.equal(parsed.tested, false);
  assert.match(parsed.activationError, /activation denied/);
  console.log('PASS AI manager distinguishes package installation from failed activation and skips command testing');

  console.log(`\nAI Clone & Install verification: ${checks.filter(x => x[1]).length}/${checks.length} source checks + 4 runtime checks passed`);
}).catch(error => { console.error(error); process.exitCode = 1; });
