'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const core = path.join(root, 'codespace-core-3.18.4');
const androidWeb = path.join(root, 'app', 'src', 'main', 'assets', 'codespace-web');
const appGradle = fs.readFileSync(path.join(root, 'app', 'build.gradle'), 'utf8');
const terminalSource = fs.readFileSync(path.join(core, 'src-js', '17-terminal.js'), 'utf8');
const terminalAndroid = fs.readFileSync(path.join(androidWeb, 'js', '17-terminal.js'), 'utf8');
const activity = fs.readFileSync(path.join(root, 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'MainActivity.kt'), 'utf8');
const nativePty = fs.readFileSync(path.join(root, 'app', 'src', 'main', 'cpp', 'native-pty.cpp'), 'utf8');
const nativeApi = fs.readFileSync(path.join(root, 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'NativePty.kt'), 'utf8');
const html = fs.readFileSync(path.join(androidWeb, 'index.html'), 'utf8');
const manifest = JSON.parse(fs.readFileSync(path.join(core, 'package.json'), 'utf8'));
const packages = [
  { name: '@xterm/xterm', version: '6.0.0', integrity: 'TQwDdQGtwwDt+2cgKDLn0IRaSxYu1tSUjgKarSDkUM0ZNiSRXFpjxEsvc/Zgc5kq5omJ+V0a8/kIM2WD3sMOYg==' },
  { name: '@xterm/addon-fit', version: '0.11.0', integrity: 'jYcgT6xtVYhnhgxh3QgYDnnNMYTcf8ElbxxFzX0IZo+vabQqSPAjC3c1wJrKB5E19VwQei89QCiZZP86DCPF7g==' }
];
let passed = 0;
let failed = 0;
let informational = 0;
function check(label, ok) {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${label}`);
  if (ok) passed++; else failed++;
}
function info(label) { console.log(`INFO ${label}`); informational++; }

check('canonical Android terminal module matches the bundled Android module byte-for-byte', terminalSource === terminalAndroid);
check('terminal app uses an actual native Android PTY bridge', /forkpty\(/.test(nativePty) && /external fun startWithEnv/.test(nativeApi));
check('PTY writer handles all bytes and retries interrupted writes', /while \(offset < static_cast<size_t>\(length\)\)/.test(nativePty) && /errno == EINTR/.test(nativePty));
check('PTY shell exports xterm-256color and truecolor', /make_env_entry\("TERM", "xterm-256color"\)/.test(nativePty) && /make_env_entry\("COLORTERM", "truecolor"\)/.test(nativePty));
check('Android HTTP bridge routes start/read/write/resize/stop to native PTY handlers', ['/term/start', '/term/read', '/term/write', '/term/resize', '/term/stop'].every(route => activity.includes(`"${route}"`)));
check('native PTY write is bounded to 16 KiB and returns write status', /bytes\.size <= 16_384/.test(activity) && /put\("written", written\)/.test(activity));
check('Android PTY reader incrementally decodes UTF-8', /newDecoder\(\)[\s\S]{0,250}onMalformedInput/.test(activity) && /inputBuffer\.compact\(\)/.test(activity));
check('Android local asset URL wins when CodeSpaceNative exists, even with a remote bridge selected', /window\.CodeSpaceNative\s*&&\s*location\.protocol\s*===\s*'file:'/.test(terminalSource) && /file:\/\/\/android_asset\/codespace-web/.test(terminalSource));
check('terminal stylesheet is awaited before xterm scripts are loaded', terminalSource.indexOf('await cssJob') >= 0 && terminalSource.indexOf('await cssJob') < terminalSource.indexOf("load(asset('xterm.js'))"));
check('xterm and FitAddon browser globals are validated before mounting', /typeof window\.Terminal !== 'function'/.test(terminalSource) && /window\.FitAddon\.FitAddon !== 'function'/.test(terminalSource));
check('xterm mount errors remove partial DOM and preserve a usable fallback terminal', /Could not initialize xterm renderer/.test(terminalSource) && /mount\.parentNode\.removeChild\(mount\)/.test(terminalSource));
check('terminal panel has only one resize observer registration', (terminalSource.match(/new ResizeObserver\(scheduleActiveTermFit\)/g) || []).length === 1);
check('asset load failures clear the cached promise for retry', /finally \{ if \(T\.xtermLoading === loading\) T\.xtermLoading = null; \}/.test(terminalSource));
check('PTY write errors and permission denials are surfaced to the terminal', /r\.st === 'err'/.test(terminalSource) && /Terminal input failed: /.test(terminalSource));
check('queued PTY input preserves serialized write order', /if \(state\.running\) return state\.runningPromise/.test(terminalSource) && /state\.waiters\.splice\(0\)/.test(terminalSource));
check('Termux-style control/navigation keys are present in the Android UI', ['ESC','CTRL','ALT','TAB','UP','DOWN','LEFT','RIGHT','HOME','END','PGUP','PGDN','INS','DEL'].every(key => html.includes(`data-term-key="${key}"`)));
check('full-screen fallback does not leak alternate-screen redraw frames', /fallbackAltScreen/.test(terminalSource) && /Full-screen terminal interface hidden/.test(terminalSource));
check('terminal fallback strips box drawing glyphs when xterm assets are unavailable', /\\u2500-\\u257f/.test(terminalSource));

for (const pkg of packages) {
  check(`${pkg.name} pinned in package.json to ${pkg.version}`, manifest.dependencies && manifest.dependencies[pkg.name] === pkg.version);
  check(`${pkg.name}@${pkg.version} pinned in Gradle with SHA-512 integrity`, appGradle.includes(`version: '${pkg.version}'`) && appGradle.includes(pkg.integrity));
}
check('Gradle downloads the official npm registry tarballs', packages.every(pkg => appGradle.includes(`https://registry.npmjs.org/${pkg.name}/-/`)));
check('Gradle verifies tarball SHA-512 before extraction', /MessageDigest\.getInstance\('SHA-512'\)/.test(appGradle) && /Cached @xterm\//.test(appGradle));
check('Gradle validates browser bundles and stylesheet before staging', /lib\/xterm\.js/.test(appGradle) && /lib\/addon-fit\.js/.test(appGradle) && /css\/xterm\.css/.test(appGradle) && /cssText\.contains\('\.xterm'\)/.test(appGradle));
check('Gradle includes generated terminal vendor directory as Android assets', /assets\.srcDirs \+= \[terminalAssetsRoot\]/.test(appGradle));
check('APK preBuild and merge-assets tasks depend on prepareTerminalAssets', /preBuild[\s\S]{0,180}prepareTerminalAssets/.test(appGradle) && /endsWith\('Assets'\)\) task\.dependsOn\('prepareTerminalAssets'\)/.test(appGradle));
check('xterm assets are loaded from local vendor path, not a runtime CDN', /base \+ '\/vendor\/'/.test(terminalSource) && !/unpkg\.com|jsdelivr\.net|cdnjs\.com/.test(terminalSource));
check('bundle builder no longer depends on npm node_modules to copy Android xterm assets', !/node_modules.*addon-fit|node_modules.*xterm\.js/.test(fs.readFileSync(path.join(root, 'build-android-web-bundle.cjs'), 'utf8')));

const generated = path.join(root, 'app', 'build', 'generated', 'terminal-assets', 'codespace-web', 'vendor');
const generatedFiles = ['xterm.js', 'xterm.css', 'addon-fit.js', 'THIRD-PARTY-XTERM-LICENSES.txt'];
if (fs.existsSync(generated)) {
  for (const file of generatedFiles) {
    const target = path.join(generated, file);
    check(`generated Gradle Android asset ${file} exists and is non-empty`, fs.existsSync(target) && fs.statSync(target).size > 100);
  }
  if (fs.existsSync(path.join(generated, 'xterm.js'))) check('generated xterm bundle contains Terminal browser code', fs.readFileSync(path.join(generated, 'xterm.js'), 'utf8').includes('Terminal'));
  if (fs.existsSync(path.join(generated, 'addon-fit.js'))) check('generated FitAddon bundle contains FitAddon browser code', fs.readFileSync(path.join(generated, 'addon-fit.js'), 'utf8').includes('FitAddon'));
} else {
  info('vendor JS/CSS are generated and SHA-512 verified by Gradle prepareTerminalAssets during APK build; this source-only check cannot download registry archives.');
}

console.log(`\\nAndroid terminal asset/source verification: ${passed} passed, ${failed} failed, ${informational} informational.`);
if (failed) process.exitCode = 1;
