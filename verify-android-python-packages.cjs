'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kotlin = read('app/src/main/java/com/codespace/android/AndroidPythonPackageManager.kt');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const runtime = read('app/src/main/python/codespace_runtime.py');
const html = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const assetHtml = read('app/src/main/assets/codespace-web/index.html');
const js = read('codespace-core-3.18.4/src-js/27-python-packages.js');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');
const checks = [
  ['native Python package manager exists', kotlin.includes('object AndroidPythonPackageManager')],
  ['installer uses official PyPI API', kotlin.includes('https://pypi.org/pypi/')],
  ['wheel downloads restricted to official files host', kotlin.includes('files.pythonhosted.org') && kotlin.includes('parsedUrl.protocol == "https"')],
  ['only universal pure-Python wheels are selected', kotlin.includes('-py3-none-any.whl')],
  ['wheel SHA-256 is checked before extraction', kotlin.includes('MessageDigest.getInstance("SHA-256")') && kotlin.includes('Wheel SHA-256 verification failed')],
  ['download and expanded content limits are enforced', kotlin.includes('MAX_WHEEL') && kotlin.includes('MAX_EXPANDED') && kotlin.includes('MAX_FILE')],
  ['archive traversal and unsupported wheel data schemes are rejected', kotlin.includes("path.split('/').any") && kotlin.includes('path.contains(".data/")')],
  ['installer never executes package build or install hooks', !kotlin.includes('ProcessBuilder') && !kotlin.includes('exec(')],
  ['installer documents and bounds its partial resolver rather than claiming pip compatibility', kotlin.includes('MAX_DEPTH = 8') && kotlin.includes('MAX_RESOLVED = 64') && activity.includes('supportsPipInstall\", false')],
  ['transitive Requires-Dist dependencies are parsed and installed recursively', kotlin.includes('parseRequiresDist(metadataText)') && /installOne\(root, dependency, depth \+ 1/.test(kotlin)],
  ['already-selected dependency versions are reused when they satisfy later constraints', kotlin.includes('satisfies(prior, requirement.specifier)') && kotlin.indexOf('val prior = resolved[key]') < kotlin.indexOf('val projectMetadata = JSONObject')],
  ['bounded PEP 440 constraints support comparisons and compatible releases', ['>=','<=','~=','!=','=='].every(op => kotlin.includes('\"'+op+'\"')) && kotlin.includes('selectVersion')],
  ['dependency markers are evaluated against the bundled Android Python target', kotlin.includes('shouldInstallRequirement') && kotlin.includes('platform_python_implementation') && kotlin.includes('sys_platform')],
  ['PEP 508 in/not-in use correct substring direction and allow reversed operands', kotlin.includes('rightValue.contains(leftValue)') && kotlin.includes('leftIsVariable.xor(rightIsVariable)') && kotlin.includes('effectiveOp')],
  ['PyPI release selection skips yanked and unsupported wheel-only releases', kotlin.includes('!file.optBoolean("yanked", false)') && kotlin.includes('!row.optBoolean("yanked", false)') && kotlin.includes('non-yanked py3-none-any wheel')],
  ['PyPI wheel selection enforces Requires-Python against the pinned CPython patch version', kotlin.includes('TARGET_PYTHON = PyVersion(listOf(3L, 13L, 16L))') && kotlin.includes('supportsTargetPython(requiresPython)') && kotlin.includes('python_full_version" -> TARGET_PYTHON.toString()')],
  ['PyPI version selection skips wheels outside the installer download-size limit', kotlin.includes('file.optLong("size", -1L) in 1..MAX_WHEEL') && kotlin.includes('row.optLong("size", -1L) in 1..MAX_WHEEL')],
  ['unsupported extras and direct URL dependencies are rejected', kotlin.includes('Python extras are not supported') && kotlin.includes('Direct URL dependencies are not supported')],
  ['dependency failures roll back packages added for that request', kotlin.includes('changes.asReversed()') && kotlin.includes('deleteRecursively()')],
  ['package install and removal are serialized', /@Synchronized\s+fun install/.test(kotlin) && /@Synchronized\s+fun remove/.test(kotlin)],
  ['list/install/remove routes are registered', ['/runtime/python/packages/list','/runtime/python/packages/install','/runtime/python/packages/remove'].every(x => activity.includes(x))],
  ['install and removal require Android approval', activity.includes('Install Python packages (verified pure-Python wheels)') && activity.includes('Remove Python package')],
  ['SAF Python packages install into the private execution mirror', activity.includes('prepareExecutionWorkspace(); AndroidPythonPackageManager.list(localRoot)') && activity.includes('AndroidPythonPackageManager.install(localRoot, specs)')],
  ['runtime exposes pure-wheel and dependency-resolution capabilities without claiming pip', activity.includes('supportsPurePythonWheelInstall", true') && activity.includes('supportsDependencyResolution", true') && activity.includes('supportsPipInstall", false')],
  ['runtime adds installed package directories to sys.path', runtime.includes('set_site_packages') && runtime.includes('os.scandir(_SITE_PACKAGES)')],
  ['Python execution activates app-private site packages', activity.includes('set_site_packages') && activity.includes('.codespace-python/site-packages')],
  ['editor has a Python Packages dock', html.includes('csPythonPackagesPanel') && html.includes('csPythonPackageSpec')],
  ['editor can list, install and remove Python packages', js.includes('/runtime/python/packages/list') && js.includes('/runtime/python/packages/install') && js.includes('/runtime/python/packages/remove')],
  ['editor accepts comma-separated version bounds and semicolon-separated package requests', js.includes('split(/[;\\n]/)') && js.includes('requests>=2.31,<3')],
  ['editor documents automatic bounded dependency resolution and wheel limits', html.includes('pure-Python py3-none-any wheels') && html.includes('bounded PEP 440 dependency resolution')],
  ['Android HTML preserves Python package UI with native workspace adaptation', html.includes('id="csPythonPackagesPanel"') && assetHtml.includes('id="csPythonPackagesPanel"') && assetHtml.includes('id="wsbar"')],
  ['Android bundle includes the Python package client', bundle.includes('Android Local Python package manager') && bundle.includes('/runtime/python/packages/install')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Python package manager checks passed`);
process.exitCode = failed ? 1 : 0;
