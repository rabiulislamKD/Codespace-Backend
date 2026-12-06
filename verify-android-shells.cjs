'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const ptyKt = read('app/src/main/java/com/codespace/android/NativePty.kt');
const ptyCpp = read('app/src/main/cpp/native-pty.cpp');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const dock = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const html = read('codespace-core-3.18.4/my-chat-agent-v3.html');
const assetHtml = read('app/src/main/assets/codespace-web/index.html');
const css = read('codespace-core-3.18.4/css/07-extras.css');
const assetCss = read('app/src/main/assets/codespace-web/css/07-extras.css');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');
const checks = [
  ['Android reports the actually resolved shell, not a hardcoded Bash version', /androidShellStatus\(\)[\s\S]{0,400}put\("executable"/.test(activity) && /put\("shell", androidShellStatus\(\)\.optString\("executable"/.test(activity) && /Bundled Bash is reported only when its verified executable actually exists/.test(activity)],
  ['Bash is exposed only from the verified app-private runtime', /AndroidBashRuntime\.ensureInstalled/.test(activity) && /androidBashExecutable\(\)/.test(activity)],
  ['Bash runtime is ABI matched, hash checked and installed executable', /Build\.SUPPORTED_ABIS/.test(read('app/src/main/java/com/codespace/android/AndroidBashRuntime.kt')) && /sha256\(temp\) != expected/.test(read('app/src/main/java/com/codespace/android/AndroidBashRuntime.kt')) && /setExecutable\(true/.test(read('app/src/main/java/com/codespace/android/AndroidBashRuntime.kt'))],
  ['Bash absence returns a direct error instead of silently substituting sh', /Bundled Android Bash is unavailable[\s\S]{0,250}choose shell=sh/.test(activity)],
  ['runtime advertises Bash only when the validated executable exists', /if \(androidBashExecutable\(\) != null\) shells\.put\(JSONObject\(\)\.put\("id", "bash"\)/.test(activity)],
  ['interactive terminal resolves the selected shell before approval', /val shellExecutable = androidShellExecutable\(shell\)/.test(activity) && /NativePty\.startWithEnv\([^\n]+shellExecutable\.absolutePath/.test(activity)],
  ['one-shot shell commands use the same selected shell executable', /ProcessBuilder\(launchArgs\)/.test(activity) && /linker64/.test(activity)],
  ['terminal inventory reports the actual session shell', /\.put\("pty", s\.ptyPid > 0\)\.put\("shell", s\.shell\)/.test(activity)],
  ['Kotlin JNI declaration carries the selected shell path', /start\(cwd: String, home: String, tmp: String, shell: String, cols: Int, rows: Int\)/.test(ptyKt)],
  ['native PTY execve launches the selected shell path', /jstring jshell/.test(ptyCpp) && /if \(use_android_linker\) execve\(linker_path, linker_argv, envp\);[\s\S]{0,100}else execve\(shell, shell_argv, envp\);/.test(ptyCpp)],
  ['AI tool metadata tells agents to choose only reported shells', /Choose only a shell reported by the connected runtime/.test(tools) && /bundled bash when the matching ABI runtime is included in the APK/.test(tools)],
  ['footer shortcuts invoke workspace/provider/extensions/tools/connections and toggle active panels closed', ['sbWorkspace','sbProvider','sbExtensions','sbTools','sbConnections'].every(id => assetHtml.includes('id="' + id + '"')) && ['explorer','models','ext','tools','conn'].every(view => dock.includes("showView('" + view + "')")) && dock.includes('curView === v') && dock.includes('installPanelCloseButtons') && dock.includes("close.addEventListener('click'")],
  ['Android workspace shell keeps shared styling while replacing the legacy dock with footer shortcuts', html.includes('id="chatToolDock"') && assetHtml.includes('id="wsbar"') && !assetHtml.includes('id="chatToolDock"') && ['sbBridge','sbWorkspace','sbProvider','sbExtensions','sbTools','sbConnections'].every(id => assetHtml.includes('id="' + id + '"')) && css === assetCss],
  ['generated Android bundle contains the dock event handler', bundle.includes("#chatToolDock [data-tool]") && bundle.includes("if (action === 'folder')")],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android shell and dock checks passed`);
process.exitCode = failed ? 1 : 0;
