'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const html = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const debuggerJs = read('codespace-core-3.18.4/src-js/25-editor-debugger.js');
const nodeJs = read('codespace-core-3.18.4/src-js/26-node-packages.js');
const pythonJs = read('codespace-core-3.18.4/src-js/27-python-packages.js');
const setupJs = read('codespace-core-3.18.4/src-js/28-language-servers.js');
const assetHtml = read('app/src/main/assets/codespace-web/index.html');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');
const checks = [
  ['native baseline setup route is exposed', main.includes('"/lsp/setup-baseline" -> localLanguageServerSetupBaseline()')],
  ['setup only permits app-private Local workspace', /private fun localLanguageServerSetupBaseline\(\)[\s\S]{0,180}if \(hasSafWorkspace\(\)\)/.test(main)],
  ['install requests use four explicit baseline npm package roots', ['typescript-language-server','typescript','pyright','vscode-langservers-extracted'].every(x => main.includes('"'+x+'"'))],
  ['installation requires Android native approval', /requestLocalApproval\([\s\S]{0,100}"Install baseline language servers"/.test(main)],
  ['setup explicitly keeps npm lifecycle scripts disabled', /Lifecycle scripts remain disabled/.test(main) && /"scriptsRun", false/.test(main)],
  ['existing user configuration is bounded and parsed before install', /configFile\.length\(\) <= 32_000L/.test(main) && /JSONObject\(configFile\.readText\(Charsets\.UTF_8\)\)/.test(main)],
  ['config path rejects symlinked tools/config locations', /Files\.isSymbolicLink\(toolsDir\.toPath\(\)\)/.test(main) && /Files\.isSymbolicLink\(rawConfigFile\.toPath\(\)\)/.test(main)],
  ['package entrypoints are read from package.json bin metadata', /packageJson\.opt\("bin"\)/.test(main) && /bin\.optString\(commandName/.test(main)],
  ['package entrypoints reject traversal and unsupported file types', /relative\.split\('\/'\)\.any \{ it\.isBlank\(\) \|\| it == "\." \|\| it == "\.\." \}/.test(main) && /extension !in setOf\("js", "cjs", "mjs"\)/.test(main)],
  ['package entrypoint resolution checks symlink components and canonical containment', /rawTarget = File\(rawTarget, part\)/.test(main) && /target\.path\.startsWith\(packageDir\.path \+ File\.separator\)/.test(main)],
  ['JavaScript and TypeScript use the TypeScript language server', /addServer\("javascript", "typescript-language-server"/.test(main) && /addServer\("typescript", "typescript-language-server"/.test(main)],
  ['Python uses the Pyright language server', /addServer\("python", "pyright", "pyright-langserver"/.test(main)],
  ['HTML CSS SCSS and JSON use vscode-langservers-extracted', ['html','css','scss','json'].every(x => main.includes(`addServer("${x}", "vscode-langservers-extracted"`))],
  ['valid custom language entries are preserved while stale entries are rejected', /if \(valid\) \{ merged\.put\(JSONObject\(entry\.toString\(\)\)\); existingLanguages\.add\(language\) \}/.test(main) && /Removed stale language-server configuration/.test(main) && /if \(language in existingLanguages\) return/.test(main)],
  ['configuration is written atomically with replace fallback', /StandardCopyOption\.ATOMIC_MOVE/.test(main) && /StandardCopyOption\.REPLACE_EXISTING/.test(main)],
  ['UI exposes a language-server setup panel and install action', html.includes('id="csLspSetupOpen"') && html.includes('id="csLspSetupPanel"') && html.includes('id="csLspSetupInstall"')],
  ['UI calls the native baseline install route', setupJs.includes("bcall('/lsp/setup-baseline', {})")],
  ['UI reports install/configuration failures safely as text', setupJs.includes('textContent = String(line.text') && setupJs.includes('installFailures') && setupJs.includes('unavailable')],
  ['all package panels hide language setup when switching panels', nodeJs.includes("lsp = $('csLspSetupPanel')") && pythonJs.includes("lsp = $('csLspSetupPanel')") && debuggerJs.includes("lsp=$('csLspSetupPanel')")],
  ['bundle contains language setup and Android shell preserves the shared setup panel', bundle.includes('Android Local baseline language-server setup') && bundle.includes("bcall('/lsp/setup-baseline', {})") && html.includes('id="csLspSetupPanel"') && assetHtml.includes('id="csLspSetupPanel"') && assetHtml.includes('id="wsbar"')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android LSP setup checks passed`);
process.exitCode = failed ? 1 : 0;
