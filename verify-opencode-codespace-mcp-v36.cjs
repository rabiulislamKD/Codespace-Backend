'use strict';
const fs = require('node:fs');
const assert = require('node:assert/strict');
const main = fs.readFileSync('app/src/main/java/com/codespace/android/MainActivity.kt', 'utf8');
const gateway = fs.readFileSync('app/src/main/java/com/codespace/android/AndroidOpenCodeMcpGateway.kt', 'utf8');
const js = fs.readFileSync('codespace-core-3.18.4/src-js/19-activitybar-composer.js', 'utf8');
const bundle = fs.readFileSync('app/src/main/assets/codespace-web/js/app.js', 'utf8');
const tests = [
  ['OpenCode v2 remote MCP config nested under mcp.servers', /cfg\.put\("mcp",\s*JSONObject\(\)\.put\("servers",\s*JSONObject\(\)\.put\("codespace", server\)\)\)/s.test(main)],
  ['gateway protocol explicitly uses legacy handshake', /\.put\("protocol",\s*"legacy"\)/.test(main)],
  ['remote MCP server uses current active flag and exposes direct tools, not Code Mode', /\.put\("disabled",\s*false\)/.test(main) && /\.put\("codemode",\s*false\)/.test(main) && !/\.put\("enabled",\s*true\)/.test(main)],
  ['external provider keys use the current OpenCode v2 providers settings path', /cfg\.put\("providers",\s*providers\)/.test(main) && /\.put\("settings",\s*JSONObject\(\)\.put\("apiKey"/.test(main)],
  ['new stateless 2026 protocol is not falsely advertised', !/"2026-07-28"/.test(gateway) && /2025-11-25/.test(gateway)],
  ['standalone CLI receives MCP configuration and environment', /run --standalone --format json/.test(main) && /CODESPACE_MCP_TOKEN=/.test(main) && /OPENCODE_CONFIG=/.test(main)],
  ['MCP timeout values use current object schema', /\.put\("timeout",\s*JSONObject\(\)\.put\("startup",\s*45_000\)\.put\("catalog",\s*60_000\)\.put\("execution",\s*600_000\)\)/.test(main)],
  ['MCP execution wait exceeds configured 600-second execution timeout', /future\.get\(AndroidOpenCodeMcpGateway\.TOOL_TIMEOUT_MS,\s*TimeUnit\.MILLISECONDS\)/.test(main) && /const val TOOL_TIMEOUT_MS = 610_000L/.test(gateway)],
  ['gateway binds only to loopback', /ServerSocket\(0,\s*16,\s*InetAddress\.getByName\("127\.0\.0\.1"\)\)/.test(gateway)],
  ['MCP HTTP worker and pending-socket queue are bounded', /ArrayBlockingQueue<Runnable>\(32\)/.test(gateway) && /RejectedExecutionException/.test(gateway)],
  ['protocol versions are validated per request without shared cross-session state', /protocolHeader !in supportedProtocolVersions/.test(gateway) && !/negotiatedProtocolVersion/.test(gateway)],
  ['random bearer token and constant-time comparison', /ByteArray\(32\)/.test(gateway) && /MessageDigest\.isEqual/.test(gateway)],
  ['Origin validation and bearer authentication happen before dispatch', /isAllowedOrigin\(headers\["origin"\]\)/.test(gateway) && /validBearer\(headers\["authorization"\]/.test(gateway)],
  ['bounded request headers and body', /MAX_HEADER = 16 \* 1024/.test(gateway) && /MAX_BODY = 1024 \* 1024/.test(gateway)],
  ['streamable HTTP POST-only endpoint answers GET with 405', /method != "POST"/.test(gateway) && /405,\s*"application\/json"/.test(gateway)],
  ['initialize and tools/list/call JSON-RPC methods are implemented', ['initialize', 'tools/list', 'tools/call'].every(x => gateway.includes('"' + x + '"'))],
  ['tool execution reuses CodeSpace execTool registry with AbortSignal', /execTool\(\{ name, args \}, controller\.signal\)/.test(js)],
  ['OpenCode tool calls run CodeSpace afterTool UI refresh lifecycle', /afterTool\(\{ name, args \}, normalized \|\| \{ text \}\)/.test(js) && bundle.includes('afterTool({ name, args }, normalized || { text })')],
  ['dynamic capability refresh is awaited before tool listing', /await ensureFresh\(false\)/.test(js)],
  ['cancel notifications bypass the serialized tool queue', /if \(req\.action === 'cancel'\)\s*\{\s*dispatchCancel\(callbackId, req\);\s*return;/s.test(js)],
  ['active calls can be aborted by JSON-RPC request id', /activeControllers\.get\(requestId\)/.test(js) && /active\.abort\(\)/.test(js)],
  ['queued calls can be cancelled before execution', /queuedRequestIds\.has\(requestId\)/.test(js) && /cancelledBeforeStart\.has\(requestId\)/.test(js)],
  ['Agent toggle and selected tool groups are restored', /S\.agentOn = priorAgent/.test(js) && /turnGroups = priorGroups/.test(js)],
  ['Android bundle contains the current canonical bridge implementation', bundle.includes('Cancellation queued') && bundle.includes('await ensureFresh(false)') && bundle.includes('controller.signal')],
  ['Activity stops the gateway on destruction', /AndroidOpenCodeMcpGateway\.stop\(\)/.test(main)],
];
let pass = 0;
for (const [name, predicate] of tests) {
  try { assert.ok(predicate, name); pass++; console.log('PASS', name); }
  catch { console.error('FAIL', name); process.exitCode = 1; }
}
console.log(`${pass}/${tests.length} MCP v36 source-integrity checks passed`);
