'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kt = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const helper = read('app/src/main/java/com/codespace/android/AndroidChildProcessEnvironment.kt');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const route = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const gradle = read('app/build.gradle');
const checks = [
  ['debug-only native endpoint invokes production environment helper', /private fun localSecurityEnvironmentSelfTest\(\): JSONObject[\s\S]*?require\(BuildConfig\.DEBUG\)[\s\S]*?AndroidChildProcessEnvironment\.configure\(builder, explicit\)/.test(kt)],
  ['probe launches only Android system env utility', /ProcessBuilder\("\/system\/bin\/env"\)/.test(kt)],
  ['harmless proxy, runtime injection, secret and loader variables are seeded', /"JAVA_TOOL_OPTIONS"[\s\S]*?"NODE_OPTIONS"[\s\S]*?"HTTP_PROXY"[\s\S]*?"API_ACCESS_TOKEN"[\s\S]*?"LD_PRELOAD"/.test(kt)],
  ['child process has a strict timeout and bounded captured output', /waitFor\(3, TimeUnit\.SECONDS\)/.test(kt) && /32 \* 1024/.test(kt) && /destroyForcibly\(\)/.test(kt)],
  ['result returns statuses and not child environment values', /\.put\("checks", checks\)/.test(kt) && !/\.put\("environment", output/.test(kt) && /no environment values or secrets are returned/i.test(tools)],
  ['reserved loader override rejection is checked before mutation', /configure\(guard, mapOf\("LD_PRELOAD"/.test(kt) && /guard\.environment\(\)\.toMap\(\) == beforeInvalidConfig/.test(kt)],
  ['native dev endpoint is debug-only and routed', /"\/dev\/security-selftest" -> localSecurityEnvironmentSelfTest\(\)/.test(kt) && /"\/dev\/security-selftest"/.test(kt)],
  ['Android-local endpoint routing includes the self-test', /security-selftest/.test(route)],
  ['agent tool is registered and calls the native endpoint', /name: 'android_security_selftest'/.test(tools) && /bcall\('\/dev\/security-selftest'/.test(bridge)],
  ['helper is still the central inherited-environment filter', /environment\.clear\(\)/.test(helper) && /AndroidChildProcessEnvironment\.configure/.test(kt)],
  ['release metadata advances to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)],
  ['self-test explicitly disclaims OS sandbox and live MCP/LSP coverage', /does not test MCP\/LSP live servers or create an OS-level sandbox/.test(kt)]
];
let passed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (ok) passed++; }
console.log(`${passed}/${checks.length} Android security device-self-test checks passed`);
process.exitCode = passed === checks.length ? 0 : 1;
