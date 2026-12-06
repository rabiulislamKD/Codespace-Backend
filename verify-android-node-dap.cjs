'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const adapter = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidNodeDapAdapter.kt'), 'utf8');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const tools = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/08-tools.js'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/09-browser-bridge.js'), 'utf8');
const bundle = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const checks = [
  ['DAP adapter exists', adapter.includes('internal object AndroidNodeDapAdapter')],
  ['initialize capabilities', adapter.includes('supportsConfigurationDoneRequest')],
  ['attach to local inspector', adapter.includes('AndroidNodeInspector.connect(id, port)')],
  ['configurationDone resumes only after breakpoints are configured', adapter.includes('\"configurationDone\" -> { cdp(id, \"Runtime.runIfWaitingForDebugger\")') && !adapter.includes('AndroidNodeInspector.request(id, \"Runtime.runIfWaitingForDebugger\")')],
  ['thread listing', adapter.includes('Node.js main thread')],
  ['stack trace mapping', adapter.includes('private fun stackTrace')],
  ['scope mapping', adapter.includes('private fun scopes')],
  ['variable inspection', adapter.includes('Runtime.getProperties')],
  ['evaluate expressions', adapter.includes('Debugger.evaluateOnCallFrame')],
  ['breakpoint mapping', adapter.includes('Debugger.setBreakpointByUrl') && adapter.includes('put("url", nodeUrl)') && adapter.includes('dapBreakpointIds') && adapter.includes('hitIds.put(dapId)')],
  ['continue and stepping', ['Debugger.resume','Debugger.stepOver','Debugger.stepInto','Debugger.stepOut'].every(x => adapter.includes(x))],
  ['pause mapping', adapter.includes('Debugger.pause')],
  ['stopped and continued events', adapter.includes('"stopped"') && adapter.includes('"continued"')],
  ['bounded event queue', adapter.includes('LinkedBlockingQueue(500)')],
  ['bounded expression input', adapter.includes('expression.length <= 16_000')],
  ['DAP errors return protocol failure responses', adapter.includes('put("success", false)')],
  ['native approval for attach', activity.includes('Attach Node DAP debugger')],
  ['native approval for control requests', activity.includes('Node debugger: $command')],
  ['DAP API routes', ['/runtime/node/dap/initialize','/runtime/node/dap/attach','/runtime/node/dap/request','/runtime/node/dap/events','/runtime/node/dap/disconnect'].every(x => activity.includes(x))],
  ['runtime capability declaration', activity.includes('editor-integrated DAP-compatible launch') && activity.includes('debuggerEditorIntegrated')],
  ['assistant tool definitions', ['node_dap_initialize','node_dap_attach','node_dap_request','node_dap_events'].every(x => tools.includes(x))],
  ['assistant tool bridge dispatch', ['node_dap_initialize','node_dap_attach','node_dap_request','node_dap_events'].every(x => bridge.includes("case '" + x + "'"))],
  ['Android app bundle rebuilt with DAP tools', ['node_dap_initialize','node_dap_attach','node_dap_request','node_dap_events'].every(x => bundle.includes(x))],
  ['terminal bridge recognizes DAP tools', bridge.includes('node_dap_|ext_|codebase_')],
  ['cleanup on activity destroy', activity.includes('AndroidNodeDapAdapter.clear()')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android Node DAP checks passed`);
if (failed) process.exit(1);
