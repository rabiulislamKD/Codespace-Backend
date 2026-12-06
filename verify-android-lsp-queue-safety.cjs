'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const host = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8');
const checks = [
  ['queue overflow fails the LSP session instead of silently evicting ordered protocol messages', /if \(encodedSize > MAX_QUEUE_BYTES \|\|\s*session\.inbound\.size >= MAX_QUEUED_MESSAGES \|\|\s*session\.queuedBytes \+ encodedSize > MAX_QUEUE_BYTES\)\s*\{\s*failProtocolSession/.test(host) && !/while \(session\.inbound\.isNotEmpty\(\)[\s\S]{0,500}session\.inbound\.removeFirst\(\)/.test(host)],
  ['queued messages are preserved when an overflow is detected', /session\.inbound\.addLast\(JSONObject\(message\.toString\(\)\)\)/.test(host) && /without dropping queued messages/.test(host)],
  ['response-buffer overflow fails closed rather than clearing pending responses', /session\.responses\.size >= MAX_PENDING_REQUESTS && !session\.responses\.containsKey\(responseId\)/.test(host) && /failProtocolSession\(session, "Language server exceeded the \$MAX_PENDING_REQUESTS-response buffer/.test(host) && !/session\.responses\.clear\(\)/.test(host)],
  ['protocol failure records a bounded diagnostic, stops the child and wakes blocked readers', /private fun failProtocolSession/.test(host) && /session\.alive\.set\(false\)/.test(host) && /session\.process\.destroy\(\)/.test(host) && /session\.queueLock\.notifyAll\(\)/.test(host)],
  ['normal queue reads still remove messages and update queued byte accounting', /val item = s\.inbound\.removeFirst\(\)[\s\S]*?s\.queuedBytes = \(s\.queuedBytes - item\.toString\(\)/.test(host)]
];
let failed = 0;
for (const [name, ok] of checks) {
  console.log((ok ? 'PASS' : 'FAIL') + ' ' + name);
  if (!ok) failed++;
}
console.log(`${checks.length - failed}/${checks.length} checks passed`);
process.exitCode = failed ? 1 : 0;
