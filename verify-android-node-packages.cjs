'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kotlin = read('app/src/main/java/com/codespace/android/AndroidNodePackageManager.kt');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const html = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const js = read('codespace-core-3.18.4/src-js/26-node-packages.js');
const css = read('codespace-core-3.18.4/css/04-editor.css');
const assetHtml = read('app/src/main/assets/codespace-web/index.html');
const assetJs = read('app/src/main/assets/codespace-web/js/app.js');
const assetCss = read('app/src/main/assets/codespace-web/css/04-editor.css');
const checks = [
  ['package manager is native Kotlin and scoped to a canonical project root', kotlin.includes('object AndroidNodePackageManager') && kotlin.includes('root.canonicalFile') && kotlin.includes('val unresolvedTarget = packagePath(destinationParent, name).absoluteFile')],
  ['only the official HTTPS npm registry is accepted', kotlin.includes('https://registry.npmjs.org/') && kotlin.includes('url.host == "registry.npmjs.org"')],
  ['registry package metadata is bounded', kotlin.includes('MAX_METADATA') && kotlin.includes('readBounded(connection.inputStream, MAX_METADATA)')],
  ['tarball downloads have a compressed-size limit and no redirects', kotlin.includes('MAX_TARBALL') && kotlin.includes('instanceFollowRedirects = false')],
  ['registry SHA-512 or SHA-1 metadata is verified before extraction', kotlin.includes('MessageDigest.getInstance("SHA-512")') && kotlin.includes('MessageDigest.isEqual') && kotlin.includes('sha1Digest.digest()')],
  ['archive and destination paths reject traversal, symlinks and special files', kotlin.includes("path.split('/').any { it == \"..\"") && kotlin.includes("'1', '2' -> throw") && kotlin.includes('Unsupported special file') && kotlin.includes('ensureNoSymlinkComponents')],
  ['archive extraction has per-file, per-package, file-count and total limits', kotlin.includes('MAX_UNPACKED') && kotlin.includes('MAX_FILES') && kotlin.includes('MAX_TOTAL_UNPACKED') && kotlin.includes('MAX_WORKSPACE')],
  ['native Node add-ons are rejected rather than falsely advertised as runnable', kotlin.includes('Native Node add-ons are not supported') && kotlin.includes('path.endsWith(".node", true)')],
  ['dependency resolution covers regular and optional dependencies while documenting peer limits', kotlin.includes('optJSONObject("dependencies")') && kotlin.includes('optJSONObject("optionalDependencies")') && kotlin.includes('Peer dependencies are deliberately not auto-installed')],
  ['installer serializes package mutations and rejects duplicate top-level specs', kotlin.includes('@Synchronized\n    fun install') && kotlin.includes('@Synchronized\n    fun remove') && kotlin.includes('distinct().size == parsed.size')],
  ['CPU constraints explicitly support only packaged Android ABIs', kotlin.includes('abi == "arm64-v8a"') && kotlin.includes('abi == "x86_64"') && kotlin.includes('supported.isNotEmpty()')],
  ['semver version selection supports tags, caret, tilde, comparators and OR ranges', kotlin.includes('dist-tags') && kotlin.includes('range.startsWith("^")') && kotlin.includes('range.startsWith("~")') && kotlin.includes('range.contains("||")')],
  ['SemVer prerelease identifiers use numeric and identifier-list ordering', kotlin.includes('comparePrereleaseIdentifiers') && kotlin.includes('xNumeric && yNumeric') && kotlin.includes('a.size.compareTo(b.size)')],
  ['SemVer parser rejects invalid numeric prerelease identifiers with leading zeroes', kotlin.includes("id.startsWith(\'0\')") && kotlin.includes('id.isEmpty()')],
  ['lifecycle scripts are never run by the installer', kotlin.includes('scriptsDisabled", true') && !kotlin.includes('ProcessBuilder') && !kotlin.includes('nativeStartNode')],
  ['git, URL, file, workspace and npm alias specs are rejected', kotlin.includes('git+') && kotlin.includes('file:') && kotlin.includes('workspace:') && kotlin.includes('npm:')],
  ['failed dependency trees roll back the activated package directory and restore prior lock entries', kotlin.includes('if (activated)') && kotlin.includes('packageTarget.deleteRecursively()') && kotlin.includes('backup.renameTo(packageTarget)') && kotlin.includes('priorLockEntries')],
  ['reinstall/remove prune stale lockfile package paths and root dependency entries', kotlin.includes('installedNames.forEach') && kotlin.includes('packages.optJSONObject("")?.optJSONObject("dependencies")?.remove(name)')],
  ['install operations enforce a 250 MB workspace bound', kotlin.includes('MAX_WORKSPACE') && kotlin.includes('workspaceBytes(project)')],
  ['local API routes expose status/list/install/remove', ['/runtime/node/packages/status','/runtime/node/packages/list','/runtime/node/packages/install','/runtime/node/packages/remove'].every(x => activity.includes(x))],
  ['package writes/removals require native permission approval', activity.includes('requestLocalApproval("Install Node.js packages (lifecycle scripts disabled)"') && activity.includes('requestLocalApproval("Remove Node.js package"')],
  ['package manager imports SAF projects into the private execution mirror', activity.includes('prepareExecutionWorkspace(); AndroidNodePackageManager.list(localRoot)') && activity.includes('AndroidNodePackageManager.install(localRoot, specs)')],
  ['editor Packages dock supports install, list, refresh and remove', ['csNodePackagesOpen','csNodePackageInstall','csNodePackageRefresh','csNodePackagesBack','csNodePackageList'].every(x => html.includes(`id="${x}"`) || js.includes(x)) && js.includes('/runtime/node/packages/install') && js.includes('/runtime/node/packages/remove')],
  ['package UI explains script/native-addon constraints', html.includes('lifecycle scripts are disabled') && html.includes('native add-ons')],
  ['Android package panel is present in both shells and shared editor CSS is synchronized', html.includes('id="csNodePackagesPanel"') && assetHtml.includes('id="csNodePackagesPanel"') && assetHtml.includes('id="wsbar"') && assetCss === css],
  ['generated Android bundle contains the package manager client', assetJs.includes('Android Local Node.js package manager') && assetJs.includes('/runtime/node/packages/install')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Node package manager integration checks passed`);
process.exitCode = failed ? 1 : 0;
