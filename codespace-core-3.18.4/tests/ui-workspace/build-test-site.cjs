// Builds a test copy of the app: same HTML/CSS/modules, but the bundle is NOT wrapped in an IIFE so tests can reach internals.
const fs = require('fs'), path = require('path');
const src = path.resolve(__dirname, '../../..');
const web = path.join(src, 'app/src/main/assets/codespace-web');
const out = path.join(require('os').tmpdir(), 'codespace-ui-test-site');
fs.rmSync(out, { recursive: true, force: true });
fs.cpSync(web, out, { recursive: true });
const dir = path.join(src, 'codespace-core-3.18.4/src-js');
const files = fs.readdirSync(dir).filter(n => /^\d{2}-.*\.js$/.test(n)).sort();
const code = files.map(n => { let s = fs.readFileSync(path.join(dir, n), 'utf8'); if (n.startsWith('01-')) s = s.replace(/^'use strict';\r?\n/, ''); return s; }).join('');
fs.writeFileSync(path.join(out, 'js/app.js'), code);
console.log('test site built', files.length, 'modules');
