'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const canonicalHtml = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const androidHtml = read('app/src/main/assets/codespace-web/index.html');
const canonicalJs = read('codespace-core-3.18.4/src-js/17-terminal.js');
const androidJs = read('app/src/main/assets/codespace-web/js/17-terminal.js');
const canonicalCss = read('codespace-core-3.18.4/css/01-base.css');
const androidCss = read('app/src/main/assets/codespace-web/css/01-base.css');
const androidBundle = read('app/src/main/assets/codespace-web/js/app.js');
const desktopBundle = read('codespace-core-3.18.4/js/app.js');
const checks = [
  ['Android terminal has one full-screen terminal surface', /id="termScreen" class="term-screen"/.test(androidHtml)],
  ['canonical workspace uses the same inline terminal surface', /id="termScreen" class="term-screen"/.test(canonicalHtml)],
  ['no separate Send button remains in either terminal layout', !/id="termSend"|aria-label="Send command"/.test(androidHtml + canonicalHtml)],
  ['no separate termIn input row remains', !/id="termIn"/.test(androidHtml + canonicalHtml)],
  ['legacy fake prompt echo and cursor elements are removed', !/termInputEcho|termInputCursor/.test(androidHtml + canonicalHtml + androidBundle)],
  ['command editor is visually inline at the prompt, not a separate input box', /id="termPromptLine" class="term-prompt-line"><span class="prompt" id="termPrompt">[\s\S]*?<input id="termCmd" class="term-inline-input"/.test(androidHtml) && /\.term-inline-input\{[^}]*background:transparent/.test(androidCss)],
  ['typed pipe-mode command is entered directly at the shell prompt', /id="termPromptLine"/.test(androidHtml) && /id="termCmd" class="term-inline-input"/.test(androidHtml) && /field\.classList\.toggle\('term-inline-input', !rawPtyCapture\)/.test(canonicalJs)],
  ['PTY raw fallback hides the duplicate visual prompt while keeping direct keyboard capture', /const rawPtyCapture = !!\(t && t\.pty && !T\.xterms\.has\(t\.id\)\)/.test(canonicalJs) && /if \(prompt\) prompt\.hidden = rawPtyCapture/.test(canonicalJs)],
  ['PTY keystrokes are batched in order before bridge writes', /function queueTermInput\(id, data\)/.test(canonicalJs) && /state\.buffer \+= data/.test(canonicalJs) && /term\.onData\(data => \{ if \(T\.active === t\.id\) queueTermInput/.test(canonicalJs)],
  ['Enter submits a pipe command or sends carriage return to a PTY', /if \(t && t\.pty\) \{\s*syncPtyDraft\(e\.target\);\s*queueTermInput\(t\.id, '\\r'\)/.test(canonicalJs) && /else await submitTermCommand\(\)/.test(canonicalJs)],
  ['PTY backspace, arrows, Tab and Ctrl-C are forwarded as terminal controls', /ArrowUp: '\\x1b\[A'/.test(canonicalJs) && /queueTermInput\(t\.id, '\\t'\)/.test(canonicalJs) && /controls\[key\]/.test(canonicalJs) && /'\\x7f'/.test(canonicalJs)],
  ['non-PTY command reaches the bridge with a line ending', /bApproved\('\/term\/write', \{ id, data: cmd \+ ending \}/.test(canonicalJs)],
  ['Run Active File can still dispatch Enter through the shared terminal command capture', /cmd\.dispatchEvent\(new KeyboardEvent\('keydown', \{ key: 'Enter', bubbles: true \}\)\)/.test(read('codespace-core-3.18.4/src-js/22-menubar.js'))],
  ['Android and canonical terminal modules are identical', canonicalJs === androidJs],
  ['desktop and Android browser bundles are identical', desktopBundle === androidBundle],
  ['canonical and Android terminal styles are identical', canonicalCss === androidCss],
  ['both layouts remove legacy Send-button references', !/termSend|term-send/.test(canonicalJs + androidBundle + canonicalCss)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\nTerminal inline-screen checks: ${checks.length - failed}/${checks.length} passed`);
process.exitCode = failed ? 1 : 0;
