'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const coreRoot = path.join(root, 'codespace-core-3.18.4');
const sourceDir = path.join(coreRoot, 'src-js');
const manifestPath = path.join(sourceDir, 'manifest.json');
const androidJsDir = path.join(root, 'app', 'src', 'main', 'assets', 'codespace-web', 'js');
const desktopJsDir = path.join(coreRoot, 'js');
const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));
if (!Array.isArray(manifest.core) || !manifest.core.length || manifest.pwa !== '99-pwa-install.js') {
  throw new Error('Invalid src-js manifest: core modules and PWA entry must be declared.');
}
const sourceModules = manifest.core.filter(name => /^\d{2}-.*\.js$/.test(name));
const expectedModules = fs.readdirSync(sourceDir).filter(name => /^\d{2}-.*\.js$/.test(name) && name !== manifest.pwa).sort();
if (JSON.stringify(sourceModules) !== JSON.stringify(expectedModules)) {
  throw new Error('src-js/manifest.json does not exactly match the ordered numbered module inventory.');
}
if (!manifest.core.includes('uwb-connector.js')) throw new Error('UWB connector must be listed in the source manifest.');
const orderedFiles = [...sourceModules, manifest.pwa];
const modules = orderedFiles.map(name => {
  const file = path.join(sourceDir, name);
  if (!fs.existsSync(file)) throw new Error(`Manifest module missing: ${name}`);
  let source = fs.readFileSync(file, 'utf8');
  if (name === '01-core-helpers-state.js') source = source.replace(/^'use strict';\r?\n/, '');
  if (source.includes('\0')) throw new Error(`NUL byte in ${name}`);
  return source;
});
const bundle = `\n(() => {\n'use strict';\n${modules.join('')}\n})();\n`;
for (const output of [path.join(desktopJsDir, 'app.js'), path.join(androidJsDir, 'app.js')]) {
  fs.mkdirSync(path.dirname(output), { recursive: true });
  fs.writeFileSync(output, bundle);
}
// Keep module copies in the Android asset tree byte-for-byte synchronized with canonical sources.
for (const name of [...manifest.core, manifest.pwa]) {
  const source = path.join(sourceDir, name);
  const target = path.join(androidJsDir, name);
  fs.copyFileSync(source, target);
}
// The UWB client uses a relative dynamic import in both desktop and Android browsers.
// Ship the same browser-global-compatible module at both resolved locations.
fs.copyFileSync(path.join(sourceDir, 'uwb-connector.js'), path.join(desktopJsDir, 'uwb-connector.js'));
fs.copyFileSync(path.join(sourceDir, 'uwb-connector.js'), path.join(androidJsDir, 'uwb-connector.js'));
console.log(`Built desktop and Android browser bundles from ${orderedFiles.length} manifest modules (${Buffer.byteLength(bundle)} bytes each); synchronized ${manifest.core.length + 1} source assets.`);

console.log('Android terminal vendor assets are staged by app/build.gradle:prepareTerminalAssets with pinned SHA-512-verified npm archives (no runtime CDN).');
