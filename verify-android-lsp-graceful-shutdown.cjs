'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = rel => fs.readFileSync(path.join(root, rel), 'utf8');
const host = read('app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt');
const ui = read('codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const gradle = read('app/build.gradle');
let checks = 0;
function ok(value, message) {
  checks++;
  if (!value) throw new Error(message);
}
function blockAfter(source, marker) {
  const start = source.indexOf(marker);
  if (start < 0) throw new Error('Missing source block: ' + marker);
  const open = source.indexOf('{', start);
  if (open < 0) throw new Error('Missing opening brace: ' + marker);
  let depth = 0, quote = '', escaped = false;
  for (let i = open; i < source.length; i++) {
    const c = source[i];
    if (quote) {
      if (escaped) escaped = false;
      else if (c === '\\') escaped = true;
      else if (c === quote) quote = '';
      continue;
    }
    if (c === '"' || c === "'") { quote = c; continue; }
    if (c === '{') depth++;
    else if (c === '}' && --depth === 0) return source.slice(start, i + 1);
  }
  throw new Error('Unclosed source block: ' + marker);
}
const stop = blockAfter(host, 'private fun stopSession(');
const stopAll = blockAfter(host, 'fun stopAll()');
const send = blockAfter(host, 'fun send(id: String, message: JSONObject)');
const init = blockAfter(host, 'fun initialized(id: String)');
const ensure = blockAfter(ui, 'async function androidLspEnsureSession(');

ok(/val initialized: AtomicBoolean = AtomicBoolean\(false\)/.test(host), 'Native session must track completed LSP initialization');
ok(/protocolError\.append\('\\n'\)/.test(host), 'Protocol error separation must use a valid Kotlin newline character literal');
ok(/val stopping: AtomicBoolean = AtomicBoolean\(false\)/.test(host), 'Native session must expose an explicit stopping state');
ok(/\.put\("stopping", s\.stopping\.get\(\)\)/.test(host) && /\.put\("processAlive", s\.process\.isAlive\)/.test(host), 'Native status must publish the stopping state');
ok(/\.put\("initialized", s\.initialized\.get\(\)\)/.test(host), 'Native status must publish initialization state');
ok(/val result = notify\(id, "initialized", JSONObject\(\)\)[\s\S]*s\.initialized\.set\(true\)/.test(init), 'Session must be marked initialized only after notification send succeeds');
ok(/require\(!s\.stopping\.get\(\)\)/.test(send), 'Regular client writes must be rejected once shutdown starts');
ok(/\.put\("method", "shutdown"\)/.test(stop), 'Graceful stop must send the LSP shutdown request');
ok(/awaitResponse\(s, requestId, shutdownTimeoutMs\)/.test(stop), 'Shutdown must wait for the correlated shutdown response');
ok(stop.indexOf('awaitResponse(s, requestId') < stop.indexOf('.put("method", "exit")'), 'Exit notification must only be sent after the shutdown response');
ok(/if \(response != null\)[\s\S]*\.put\("method", "exit"\)/.test(stop), 'No exit notification may be sent if shutdown response times out');
ok(/runCatching \{ s\.stdin\.close\(\) \}/.test(stop), 'Stop must close stdin after handshake or before fallback termination');
ok(/s\.process\.destroy\(\)/.test(stop) && /s\.process\.destroyForcibly\(\)/.test(stop), 'Stop must provide normal and forceful termination fallbacks');
ok(/waitForExit\(s, exitTimeoutMs\)/.test(stop) && /waitForExit\(s, terminateTimeoutMs\)/.test(stop), 'Process wait stages must be bounded');
ok(/if \(!session\.stopRequested\.get\(\)\)[\s\S]*session\.process\.destroy\(\)/.test(host), 'Reader EOF must not race an intentional shutdown handshake');
ok(/val targets = sessions\.values\.filter \{ it\.process\.isAlive \}/.test(stopAll), 'Activity teardown must target only live children');
ok(/TimeUnit\.MILLISECONDS\.toNanos\(1200\)/.test(stopAll), 'Activity teardown must use a shared bounded deadline');
ok(/worker\.join\(remaining\)/.test(stopAll), 'Activity teardown must join workers only for the remaining shared deadline');
ok(/session\.process\.destroyForcibly\(\)/.test(stopAll), 'Activity teardown must force-clean children that exceed the shared deadline');
ok(/rows\.find\(x=>x\.running&&!x\.stopping&&x\.language===normalized\)/.test(ensure), 'UI must not reuse a process during native shutdown');
ok(/if\(stoppingSession\).*return null/s.test(ensure) && /x\.stopping&&x\.processAlive===true/.test(ensure), 'UI must defer new starts while the prior process is stopping');
ok(/versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle), 'Android release metadata must advance to v51.25');
console.log(`Android LSP graceful-shutdown verifier: ${checks}/${checks} checks passed`);
