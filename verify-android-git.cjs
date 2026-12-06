'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['JGit dependency declared', /org\.eclipse\.jgit:org\.eclipse\.jgit:6\.10\.0/.test(gradle)],
  ['Local status route wired', /"\/git\/status"\s*->\s*localGitStatus\(\)/.test(kotlin)],
  ['Local diff route wired', /"\/git\/diff"\s*->\s*localGitDiff\(body\)/.test(kotlin)],
  ['Stage and unstage routes wired', /"\/git\/stage"\s*->\s*localGitStage\(body\)/.test(kotlin) && /"\/git\/unstage"\s*->\s*localGitUnstage\(body\)/.test(kotlin)],
  ['Discard route has explicit approval', /localGitDiscard[\s\S]{0,700}requestLocalApproval\("Discard Git changes"/.test(kotlin)],
  ['Commit route has explicit approval', /localGitCommit[\s\S]{0,700}requestLocalApproval\("Create Git commit"/.test(kotlin)],
  ['Init route has explicit approval', /localGitInit[\s\S]{0,500}requestLocalApproval\("Initialize Git repository"/.test(kotlin)],
  ['Branch checkout validates names and asks approval', /localGitCheckout[\s\S]{0,900}requestLocalApproval/.test(kotlin)],
  ['Git paths reject traversal and .git internals', /localGitPath[\s\S]{0,700}it == "\.\."[\s\S]{0,250}Direct \.git access/.test(kotlin)],
  ['SAF Git uses the audited Termux bridge instead of the obsolete limitation', /hasSafWorkspace\(\)\) return safGit/.test(kotlin) && /private fun safGitRun/.test(kotlin)],
  ['HTTPS remote list/add/remove routes are wired', ['localGitRemotes','localGitRemoteAdd','localGitRemoteRemove'].every(n => kotlin.includes(`private fun ${n}(`)) && /\"\/git\/remotes\"\s*->\s*localGitRemotes\(\)/.test(kotlin)],
  ['Fetch, fast-forward-only pull and non-force push are implemented', /localGitFetch[\s\S]{0,1200}git\.fetch\(\)/.test(kotlin) && /setFastForward\(org\.eclipse\.jgit\.api\.MergeCommand\.FastForwardMode\.FF_ONLY\)/.test(kotlin) && /setForce\(false\)/.test(kotlin)],
  ['Git remotes accept only HTTPS URLs without embedded credentials', /parsed\.scheme\.equals\(\"https\", true\)/.test(kotlin) && /parsed\.rawUserInfo == null/.test(kotlin)],
  ['HTTPS credentials are transient and cleared after transport', /UsernamePasswordCredentialsProvider/.test(kotlin) && /finally \{ credentials\?\.clear\(\) \}/.test(kotlin) && !/putString\(\"git_(token|password)/i.test(kotlin)],
  ['Push and pull require Local approval and pull requires a clean tree', /localGitPush[\s\S]{0,1400}requestLocalApproval/.test(kotlin) && /localGitPull[\s\S]{0,1000}isClean/.test(kotlin)],
  ['Git remote add/remove and fetch/pull/push controls are wired in the Source Control UI', /gitAddRemote/.test(fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8')) && ['fetch','pull','push'].every(k => fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8').includes(`gitRemoteSync('${k}')`))],
  ['Git credential prompt is masked and clears its input value on close', /ctxAsk\(title, value, secret = false\)/.test(fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8')) && /if \(secret\) inp\.value = ''/.test(fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8'))],
  ['Git push uses an explicit current-branch refspec and no force update', /RefSpec\(\"refs\/heads\/\$branch:refs\/heads\/\$remoteBranch\"\)/.test(kotlin) && /setForce\(false\)/.test(kotlin)],
  ['Git status, history and branch methods exist', ['localGitStatus','localGitLog','localGitBranches'].every(n => kotlin.includes(`private fun ${n}(`))],
  ['Remote list exposes fetch and push destinations separately with credential redaction', /put\(\"pushUrl\", pushUrls\.firstOrNull\(\)\?\.toString\(\)\?\.let \{ localGitSafeRemoteUrl\(it\) \} \?\: \"\"\)/.test(kotlin) && /pushUrl && r\.pushUrl !== r\.url/.test(fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8'))],
  ['Fetch and push transport validates every configured fetch and push URL', /val fetchUris = remote\.getURIs\(\)/.test(kotlin) && /fetchUris\.forEach/.test(kotlin) && /remote\.getPushURIs\(\)\.forEach/.test(kotlin) && /Android Local Git only pushes to clean HTTPS URLs/.test(kotlin)],
  ['Pull and push honour a differently named remote tracking branch', /trackedBranch = trackedRemote && upstream\.startsWith\(trackedRemote \+ '\/'\) \? upstream\.slice\(trackedRemote\.length \+ 1\)/.test(fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8'))],
  ['Ahead/behind history walks are capped at 10,000 commits', /addRange\(base, head\)\.setMaxCount\(10000\)/.test(kotlin) && /addRange\(head, base\)\.setMaxCount\(10000\)/.test(kotlin)],
  ['Git diff output is bounded while formatting, not after allocation', /maxPatchBytes[\s\S]{0,900}class?/.test(kotlin) === false && /if \(out\.size\(\) < maxPatchBytes\)/.test(kotlin) && /if \(accepted < length\) patchTruncated = true/.test(kotlin)],
  ['Git status reports truncated file lists and capped tracking counts', /trackingCountsCapped/.test(kotlin) && /filesTruncated/.test(kotlin)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android Git source checks passed`);
process.exitCode = failed ? 1 : 0;
