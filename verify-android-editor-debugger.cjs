'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const html = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const js = read('codespace-core-3.18.4/src-js/25-editor-debugger.js');
const menubar = read('codespace-core-3.18.4/src-js/22-menubar.js');
const editor = read('codespace-core-3.18.4/src-js/15-editor.js');
const css = read('codespace-core-3.18.4/css/04-editor.css');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');
const assetHtml = read('app/src/main/assets/codespace-web/index.html');
const assetCss = read('app/src/main/assets/codespace-web/css/04-editor.css');
const tests = [
  ['debug dock markup and launch/step/evaluate controls', ['csDebugPanel','csDebugLaunch','csDebugPause','csDebugContinue','csDebugNext','csDebugIn','csDebugOut','csDebugStop','csDebugStack','csDebugVars','csDebugExpr'].every(x=>html.includes(`id="${x}"`))],
  ['line-number gutter exposes breakpoint interaction', html.includes('id="edGutter" class="gutter" role="group"') && js.includes("addEventListener('click'") && js.includes('csDebugSendBreakpoints')],
  ['debug launch is restricted to Android Local and Node script extensions', js.includes("!androidLspLocal()||!B.ok") && js.includes('/\\.(?:js|cjs|mjs)$/i')],
  ['launch waits for a real Node Inspector target before attach', js.includes('/runtime/node/debug/start') && js.includes('/runtime/node/debug/targets') && js.includes('/runtime/node/dap/attach')],
  ['breakpoints are applied before configurationDone resumes target', js.indexOf('await csDebugSendBreakpoints(tab.path)') < js.indexOf("await csDebugRequest('configurationDone'")],
  ['DAP UI provides stack, scopes, variables and evaluation', ['stackTrace','scopes','variables','evaluate'].every(x=>js.includes("csDebugRequest('"+x+"'"))],
  ['DAP UI provides continue, pause and step controls', ['continue','pause','next','stepIn','stepOut'].every(x=>js.includes("csDebugControl('"+x+"'"))],
  ['event polling updates paused/running/output state', js.includes('/runtime/node/dap/events') && ['stopped','continued','output','loadedSource'].every(x=>js.includes("name==='"+x+"'"))],
  ['stop disconnects DAP and stops the Node process', js.includes('/runtime/node/dap/disconnect') && js.includes("bcall('/term/stop'")],
  ['keyboard shortcuts and Debug menu wired', ['F5','F10','F11'].every(x=>js.includes(`e.key==='${x}'`)) && menubar.includes('Launch / Continue Node Debugger') && menubar.includes('Stop Debugging')],
  ['editor repaint renders line-number breakpoint states', js.includes('csDebugPaintGutter') && editor.includes('function paintEditor()')],
  ['debugger status capability updated', activity.includes('DAP-compatible UI')],
  ['debug styles present in canonical and Android assets', css.includes('.cs-debug-panel') && assetCss===css],
  ['canonical HTML and Android shell both include the debugger panel', html.includes('csDebugPanel') && assetHtml.includes('csDebugPanel') && assetHtml.includes('id="expOpen"')],
  ['generated Android bundle contains debug panel code', bundle.includes('csDebugLaunch') && bundle.includes('/runtime/node/dap/attach')],
  ['source module is included in generated bundle', bundle.includes('integrated Android Local Node debugger')]
];
let failures=0;
for(const [name,ok] of tests){console.log(`${ok?'PASS':'FAIL'} ${name}`);if(!ok)failures++;}
console.log(`\n${tests.length-failures}/${tests.length} editor debugger integration checks passed`);
if(failures)process.exit(1);
