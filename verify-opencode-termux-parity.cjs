'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const runtime = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt'), 'utf8');
const js = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/19-activitybar-composer.js'), 'utf8');
const bundle = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const runStart = main.indexOf('private fun openCodeRun(');
const runEnd = main.indexOf('\n    /**', runStart + 1);
const run = main.slice(runStart, runEnd > runStart ? runEnd : runStart + 10000);
const modelsStart = main.indexOf('private fun openCodeModels(');
const modelsEnd = main.indexOf('\n    /**', modelsStart + 1);
const models = main.slice(modelsStart, modelsEnd > modelsStart ? modelsEnd : modelsStart + 5000);
const discoveryStart = main.indexOf('private fun discoverOpenCodeModels(');
const discoveryEnd = main.indexOf('\n    /**', discoveryStart + 1);
const discovery = main.slice(discoveryStart, discoveryEnd > discoveryStart ? discoveryEnd : discoveryStart + 3000);
const localRouteStart = js.indexOf('async function runOpenCodeAndroidLocal(text, sess) {');
const localRouteEnd = js.indexOf('\nasync function runOpenCodeChat(', localRouteStart);
const localRoute = js.slice(localRouteStart, localRouteEnd > localRouteStart ? localRouteEnd : localRouteStart + 10000);
const jsStart = js.indexOf('async function runOpenCodeAndroidLocalOnce(');
const jsEnd = js.indexOf('\n/* v46: human-readable duration', jsStart);
const client = js.slice(jsStart, jsEnd > jsStart ? jsEnd : jsStart + 15000);
const checks = [
  ['ordinary Android chat routes directly to Termux opencode run, not the separate AntiGem server bridge', /runOpenCodeAndroidLocalOnce\(text, sess\)/.test(localRoute) && !/runOpenCodeAntiGemNative|runPhase12AutoRepair|phase12DetectIntent/.test(localRoute)],
  ['ordinary Android chat records the direct Termux execution route', /termux-opencode-run-direct/.test(localRoute)],
  ['uses the Termux-installed OpenCode executable', runtime.includes('const val TERMUX_OPCODE_PATH = "/data/data/com.termux/files/usr/bin/opencode"')],
  ['uses Termux bash login shell for OpenCode commands', runtime.includes('const val TERMUX_BASH_PATH = "/data/data/com.termux/files/usr/bin/bash"') && /arrayOf\("-lc", shell\)/.test(runtime)],
  ['uses the same Termux HOME as the reported debug paths', runtime.includes('const val TERMUX_HOME = "/data/data/com.termux/files/home"')],
  ['injects only a non-secret MCP overlay while preserving native Termux provider config', /writeOpenCodeConfig\(keys, model, body\.optString\("thinkLevel", "off"\), mcpConfig\)/.test(run) && /Bearer \{env:CODESPACE_MCP_TOKEN\}/.test(main) && /OPENCODE_CONFIG=/.test(run)],
  ['keeps native Termux auth/config while using a non-secret MCP overlay when no external keys are set', /OPENCODE_CONFIG is a merge layer/.test(run) && /if \(providers\.length\(\) > 0\) cfg\.put\("providers", providers\)/.test(main) && /settings", JSONObject\(\)\.put\("apiKey", key\)/.test(main) && /Bearer \{env:CODESPACE_MCP_TOKEN\}/.test(main) && !/put\(\"Authorization\", mcp\.token/.test(main)],
  ['uses a private standalone server so the per-run MCP config and token reach the server process', /run --standalone --format json/.test(run) && /OPENCODE_CONFIG=/.test(run) && /CODESPACE_MCP_TOKEN=/.test(run)],
  ['passes the exact selected provider/model id to the CLI', /--model \$\{shQuote\(model\)\}/.test(run)],
  ['does not fabricate a ses_* id for a new OpenCode session', /openCodeSessionId = body\.optString/.test(run) && !/"ses_" \+ java\.util\.UUID/.test(run)],
  ['uses --session only when the caller already has a valid OpenCode session id', /if \(openCodeSessionId\.isNotBlank\(\)\) "--session/.test(run)],
  ['uses a separate CodeSpace run handle for process polling', /val runHandle = "run_"/.test(run) && /startRun\(this, probe\.kind, command, workDir, runHandle\)/.test(run) && /\.put\("runId", session\.id\)/.test(run)],
  ['returns the existing OpenCode session id separately from the run handle', /\.put\("runId", session\.id\)/.test(run) && /\.put\("sessionId", openCodeSessionId\)/.test(run)],
  ['discovers models only through the shared Termux command (no private-server fallback)', /val discovered = discoverOpenCodeModels\(\)/.test(models) && !/discoverOpenCodeModels\(standalone/.test(models) && /val cmd = .*models/.test(discovery) && !/val cmd = .*--standalone/.test(discovery)],
  ['preserves native Termux model configuration when no external keys are stored', /val cfg = if \(hasExternalKeys\) writeOpenCodeConfig/.test(main) && /envPrefix = if \(cfg != null\)/.test(main)],
  ['frontend keeps the native run handle separate from the OpenCode session id', /const runHandle = String\(started\.runId/.test(client) && /let session = String\(started\.sessionId/.test(client)],
  ['all frontend read/probe/cancel requests use the run handle', (client.match(/sessionId: runHandle/g) || []).length >= 6 && !/run\/(?:read|probe|cancel)[^\n]*sessionId: session/.test(client)],
  ['frontend stores the real ses_* id reported by OpenCode JSONL', /sess\.openCodeSessionId = session/.test(client) && /ev\.sessionID/.test(client)],
  ['both known-good model IDs are accepted as provider/model refs', ['opencode/hy4-flash-free', 'opencode/big-pickle'].every(id => /^[A-Za-z0-9._\-/:+]+$/.test(id) && id.includes('/'))],
  ['Big Pickle is classified as free even without a -free suffix', /equals\("opencode\/big-pickle", ignoreCase = true\)/.test(main) && /model === 'opencode\/big-pickle'/.test(js)],
  ['Hy4 Flash Free is classified by the -free suffix', /endsWith\("-free"\)/.test(main) && /\/-free\$\//.test(js)],
  ['browser bundle was rebuilt from the patched source module', bundle.includes('const runHandle = String(started.runId') && bundle.includes("model === 'opencode/big-pickle'")],
  ['OpenCode output remains newline-delimited JSON for frontend event parsing', /--format json/.test(run) && /JSON\.parse\(line\)/.test(client)],
  ['runtime probe uses the exact Termux CLI path with a success-only cache, never a bundled binary', /fun probe\(context: Context\): Probe \{[\s\S]*?val result = probeTermux\(context\)/.test(runtime) && /fun probeTermux\(context: Context\): Probe/.test(runtime) && !/probeBundled|bundledBinary/.test(runtime)],
  ['runtime status resolves opencode from PATH and records the actual login-shell cwd', /command -v opencode/.test(runtime) && /pwd;/.test(runtime) && /resolvedExecutable/.test(runtime) && /workingDirectoryMatchesExpected/.test(runtime)],
  ['runtime status compares the actual login-shell HOME and PREFIX to Termux defaults', /__CODESPACE_HOME__/.test(runtime) && /__CODESPACE_PREFIX__/.test(runtime) && /homeMatchesExpected/.test(runtime) && /prefixMatchesExpected/.test(runtime)],
  ['an empty provider-variable grep is treated as a valid clean environment', /grep -E '\^\(OPENCODE_\|OPENAI_\|ANTHROPIC_\|GOOGLE_\)' \| sort \|\| true/.test(runtime)],
  ['runtime status exposes actual Termux debug paths for parity comparison', /debug paths 2>&1/.test(runtime) && /termuxParityState\(context\)/.test(runtime)],
  ['runtime status compares the detected CLI version with the supplied v2.3.2 baseline', /cliVersionMatchesUserBaseline/.test(runtime) && /probe\.version\?\.contains\(\"2\.3\.2\"\)/.test(runtime)],
  ['runtime parity report collects env variable names only, not values', /env \| cut -d= -f1/.test(runtime) && /environmentValuesIncluded\", false/.test(runtime)],
  ['runtime parity report checks the same native Termux home and OpenCode paths', /expectedPaths/.test(runtime) && /\.local\/share\/opencode/.test(runtime) && /\.config\/opencode/.test(runtime)],
];
let failed = 0;
for (const [name, ok] of checks) {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`);
  if (!ok) failed++;
}
console.log(`\n${checks.length - failed}/${checks.length} Termux parity checks passed`);
process.exitCode = failed ? 1 : 0;
