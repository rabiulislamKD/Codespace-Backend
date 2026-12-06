const fs = require('fs');
const path = require('path');
const root = __dirname;
const native = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidNodeInspector.kt'), 'utf8');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const tools = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/08-tools.js'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/09-browser-bridge.js'), 'utf8');
const checks = [
  ['Node inspector targets use loopback HTTP endpoint', native.includes('http://127.0.0.1:$port/json/list')],
  ['WebSocket endpoint restricted to loopback and selected port', native.includes('ws.host == "127.0.0.1" && ws.port == port')],
  ['RFC6455 handshake verifies server accept hash', native.includes('Sec-WebSocket-Accept') && native.includes('expected') && native.includes('accept == expected')],
  ['WebSocket client frames are masked', native.includes('val mask = ByteArray(4)') && native.includes('out.write(mask)')],
  ['WebSocket reads enforce bounded frame size', native.includes('MAX_FRAME') && native.includes('length in 0..MAX_FRAME.toLong()')],
  ['Inspector requests correlate response IDs', native.includes('ConcurrentHashMap<Long, CompletableFuture<JSONObject>>') && native.includes('s.pending.remove(msg.optLong("id"))')],
  ['Inspector notifications are queued with bounded capacity', native.includes('LinkedBlockingQueue<JSONObject> = LinkedBlockingQueue(500)')],
  ['Debugger session requests validate methods and args', native.includes('Invalid inspector method') && native.includes('Inspector parameters exceed 256 KB')],
  ['Node debug start launches paused inspector process', activity.includes('"/runtime/node/debug/start" -> localNodeRun') && activity.includes('--inspect-brk=127.0.0.1:$debugPort')],
  ['Attach and command calls require native approval', activity.includes('requestLocalApproval("Attach Node debugger"') && activity.includes('requestLocalApproval("Send Node debugger command"')],
  ['Inspector routes are registered', ['/runtime/node/debug/targets','/runtime/node/debug/connect','/runtime/node/debug/request','/runtime/node/debug/events','/runtime/node/debug/disconnect'].every(x => activity.includes(`"${x}"`))],
  ['Assistant tools expose Node debug control', tools.includes('NODE_DEBUG_TOOLS') && tools.includes('node_debug_start') && bridge.includes("case 'node_debug_request'" )],
  ['Node runtime reports editor-integrated DAP adapter', activity.includes('debuggerEditorIntegrated') && activity.includes('Editor-integrated DAP-compatible UI')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} Android Node inspector checks passed`);
process.exitCode = failed ? 1 : 0;
