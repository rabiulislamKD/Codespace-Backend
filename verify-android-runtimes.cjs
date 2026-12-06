'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const topGradle = fs.readFileSync(path.join(root, 'build.gradle'), 'utf8');
const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const py = fs.readFileSync(path.join(root, 'app/src/main/python/codespace_runtime.py'), 'utf8');
const checks = [
  ['Chaquopy 17.2 plugin declared', /com\.chaquo\.python.*17\.2\.0/.test(topGradle)],
  ['Chaquopy plugin applied to Android app', /id 'com\.chaquo\.python'/.test(gradle)],
  ['Python 3.13 configured', /version\s*=\s*'3\.13'/.test(gradle)],
  ['release packages the supported ARM64 Android ABI', /abiFilters\s+'arm64-v8a'/.test(gradle) && !/abiFilters[^\n]*x86_64/.test(gradle)],
  ['bundled Python starts during Activity creation', /if \(!Python\.isStarted\(\)\) Python\.start\(AndroidPlatform\(this@MainActivity\)\)/.test(kotlin)],
  ['Python runtime status endpoint is wired', /"\/runtime\/status"\s*->\s*localRuntimeStatus\(\)/.test(kotlin)],
  ['Python file execution endpoint is wired', /"\/runtime\/python\/run"\s*->\s*localPythonRun\(body, true\)/.test(kotlin)],
  ['Python inline execution endpoint is wired', /"\/runtime\/python\/exec"\s*->\s*localPythonRun\(body, false\)/.test(kotlin)],
  ['native user approval required', /localPythonRun[\s\S]{0,3800}requestLocalApproval\(action/.test(kotlin)],
  ['SAF Python execution imports and exports a private mirror', /prepareExecutionWorkspace\(\)/.test(kotlin) && /finishExecutionWorkspace\(\)/.test(kotlin) && /AndroidSafExecutionWorkspace\.syncIn/.test(kotlin)],
  ['Python source size limit enforced', /512 \* 1024/.test(kotlin)],
  ['Python timeout capped at 120 seconds', /coerceIn\(1, 120\)/.test(kotlin)],
  ['Python executions serialized', /synchronized\(pythonExecutionLock\)/.test(kotlin)],
  ['Python runner uses a cooperative deadline trace', /sys\.settrace\(deadline_trace\)/.test(py)],
  ['Python runner bounds stdout and stderr', /class BoundedWriter/.test(py)],
  ['Python runner restores process-global state', /sys\.path\[:\] = old_path/.test(py) && /os\.chdir\(old_cwd\)/.test(py)],
  ['Python runner restores script search path and current directory', /script_dir = os\.path\.dirname\(os\.path\.abspath\(filename\)\)/.test(py) && /sys\.path\[:\] = old_path/.test(py)],
  ['Node runtime status reports bundled Node 24', /BuildConfig\.NODE_RUNTIME_INCLUDED/.test(kotlin) && /nodejs-mobile/.test(kotlin)],
  ['Node run and inline execution endpoints are wired', /"\/runtime\/node\/run", \"\/runtime\/node\/exec\" -> localNodeRun\(body\)/.test(kotlin)],
  ['Python status advertises SAF private-mirror execution', /executionAvailable\", pythonReady/.test(kotlin) && /requiresAppPrivateWorkspace\", false/.test(kotlin) && /private-saf-mirror/.test(kotlin)],
  ['existing terminal command flow can dispatch Python scripts', /val pythonInvocation = shell == "python" \|\| shell == "python3" \|\| shell == "python3\.13"/.test(kotlin) && /return localPythonRun\(JSONObject\(\)\.put\("path", scriptPath\)/.test(kotlin)],
  ['Python script paths use the Local workspace jail', /val script = safeFile\(rawPath\)\.canonicalFile/.test(kotlin) && /Python script must be an existing \.py file/.test(kotlin)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android runtime source checks passed`);
process.exitCode = failed ? 1 : 0;
