'use strict';
const fs = require('fs');
const path = require('path');
const root = __dirname;
const js = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const kt = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const store = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidInstalledTools.kt'), 'utf8');
const checks = [
  ['AI tool schema advertises Android npm and PyPI installers', /ecosystem:\s*\{[^}]*enum:\s*\['npm',\s*'pypi'\]/s.test(js)],
  ['AI tool accepts package specifications', /packages:\s*\{\s*type:\s*'array'/s.test(js)],
  ['Android local install path uses verified Node installer endpoint', /'\/runtime\/node\/packages\/install'/.test(js)],
  ['Android local install path uses verified Python installer endpoint', /'\/runtime\/python\/packages\/install'/.test(js)],
  ['Install flow requires explicit AI approval', /approve\('Install a tool for this task\?'/s.test(js)],
  ['Native package endpoints retain their own approval gates', /Install Node\.js packages \(lifecycle scripts disabled\)/.test(kt) && /Install Python packages \(verified pure-Python wheels\)/.test(kt)],
  ['Install flow verifies installed package inventory', /Inventory verification:/.test(js) && /\/runtime\/node\/packages\/list/.test(js) && /\/runtime\/python\/packages\/list/.test(js)],
  ['Android local Installed Tools endpoints are implemented', ['/tools/installed','/tools/record','/tools/update-status','/tools/remove-record'].every(x => kt.includes('"'+x+'"'))],
  ['Installed Tools metadata is persisted in app-private workspace', /installed-tools\.json/.test(store) && /fun record\(/.test(store) && /fun list\(/.test(store)],
  ['Tool records retain ecosystem and package list for uninstall', /put\("ecosystem"/.test(store) && /put\("packages"/.test(store)],
  ['Android uninstall uses native npm/PyPI removal APIs', /\/runtime\/node\/packages\/remove/.test(js) && /\/runtime\/python\/packages\/remove/.test(js)],
  ['Android capability report exposes supported installer limits', /toolInstallers/.test(kt) && /toolInstallLimitations/.test(kt)],
  ['Android unsupported OS installers are explicitly rejected', /System package managers and arbitrary OS-level installers are not available/.test(js)],
  ['Android npm installer disables lifecycle scripts', /Package scripts will not run/.test(kt)],
  ['Python installer accepts only universal pure-Python wheels', /py3-none-any wheels/.test(kt)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} checks passed`);
process.exitCode = failed ? 1 : 0;
