'use strict';
const fs=require('node:fs'),path=require('node:path');
const root=__dirname;
const main=fs.readFileSync(path.join(root,'app/src/main/java/com/codespace/android/MainActivity.kt'),'utf8');
const source=fs.readFileSync(path.join(root,'codespace-core-3.18.4/src-js/16-explorer.js'),'utf8');
const tools=fs.readFileSync(path.join(root,'codespace-core-3.18.4/src-js/08-tools.js'),'utf8');
const bridge=fs.readFileSync(path.join(root,'codespace-core-3.18.4/src-js/09-browser-bridge.js'),'utf8');
const bundle=fs.readFileSync(path.join(root,'app/src/main/assets/codespace-web/js/app.js'),'utf8');
const checks=[
 ['Android /fs/write accepts Base64 binary payloads', main.includes('body.optString("b64", "")') && /Base64\.decode\(base64, Base64\.DEFAULT\)/.test(main)],
 ['binary and text uploads are mutually exclusive and size-bounded', main.includes('Send either text content or Base64 binary data') && main.includes('8 * 1024 * 1024')],
 ['SAF file writes preserve binary bytes', /private fun safFsWrite\([\s\S]{0,1600}contentResolver\.openOutputStream\(target\.uri, "wt"\)\?\.use \{ it\.write\(bytes\) \}/.test(main)],
 ['Local file writes use raw bytes rather than UTF-8 text conversion', /private fun localFsWrite\([\s\S]{0,1500}file\.outputStream\(\)\.use \{ it\.write\(bytes\) \}/.test(main)],
 ['APK metadata inspection endpoint is routed', main.includes('"/apk/inspect" -> localApkInspect')],
 ['APK manifest metadata is parsed with PackageManager', main.includes('packageManager.getPackageArchiveInfo')],
 ['APK inspection reports permissions activities and DEX files', ['requestedPermissions','info?.activities','dexFiles'].every(x=>main.includes(x))],
 ['APK extraction endpoint is routed', main.includes('"/apk/extract" -> localApkExtract')],
 ['APK extraction rejects traversal and enforces expansion limits', main.includes('Unsafe APK archive path rejected') && main.includes('180L * 1024L * 1024L')],
 ['APK extraction never claims to decompile DEX', main.includes('.put("decompiled", false)')],
 ['AI has read-only inspect_apk and approval-gated extract_apk tools', tools.includes("name: 'inspect_apk'") && tools.includes("name: 'extract_apk'") && bridge.includes("case 'inspect_apk'") && bridge.includes("case 'extract_apk'")],
 ['APK and DEX formats are uploaded as binary files', /rar\|apk\|aab\|aar\|dex\|odex\|vdex/.test(source)],
 ['binary upload limit matches Android native limit', source.includes('8 * 1024 * 1024')],
 ['generated Android bundle contains current APK tools', bundle.includes("case 'inspect_apk'") && bundle.includes("case 'extract_apk'") && bundle.includes('apk|aab|aar|dex')]
];
let failed=0;for(const [name,ok] of checks){console.log(`${ok?'PASS':'FAIL'} ${name}`);if(!ok)failed++;}
console.log(`\n${checks.length-failed}/${checks.length} binary/APK checks passed`);process.exitCode=failed?1:0;
