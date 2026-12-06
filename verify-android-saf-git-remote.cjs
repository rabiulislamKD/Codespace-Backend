'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidTermuxGit.kt'), 'utf8');
const policy = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/TermuxGitPolicy.kt'), 'utf8');
const ui = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['SAF fetch, pull and push dispatch through the SAF-specific Termux Git handlers', /private fun localGitFetch\(body: JSONObject\): JSONObject \{\s*if \(hasSafWorkspace\(\)\) return safGitFetch\(body\)/.test(main) && /private fun localGitPull\(body: JSONObject\): JSONObject \{\s*if \(hasSafWorkspace\(\)\) return safGitPull\(body\)/.test(main) && /private fun localGitPush\(body: JSONObject\): JSONObject \{\s*if \(hasSafWorkspace\(\)\) return safGitPush\(body\)/.test(main)],
  ['Effective fetch and push URLs are expanded and validated before transport', /remote", "get-url", "--all"/.test(main) && /remote", "get-url", "--push", "--all"/.test(main) && /remoteTransportKind\(urls\)/.test(main)],
  ['Only effective HTTPS or constrained SSH URLs are allowed; file, HTTP and credential-bearing URLs are rejected', /fun isSafeHttpsRemoteUrl/.test(policy) && /fun isSafeSshRemoteUrl/.test(policy) && /uri\.rawUserInfo == null/.test(policy) && /uri\.scheme\.equals\("https", true\)/.test(policy) && /fun remoteTransportKind/.test(policy)],
  ['Fetch refspec can update only remote-tracking branches and does not prune or recurse submodules', /"fetch", "--no-tags", "--no-recurse-submodules", remote, "\+refs\/heads\/\*:refs\/remotes\//.test(main) && /validateFetch/.test(policy) && /refs\/remotes\//.test(policy)],
  ['Push uses one explicit local branch refspec and blocks force and tag pushes', /"push", "--porcelain", "--no-follow-tags", remote, "refs\/heads\/\$branch:refs\/heads\/\$remoteBranch"/.test(main) && /validatePush/.test(policy) && !/setForce\(true\)/.test(main)],
  ['Pull requires an existing commit, clean tree, named branch and no configured executable filters', /Create the first Git commit before pulling/.test(main) && /safGitRequireClean/.test(main) && /safGitCurrentBranch/.test(main) && /safGitRequireNoConfiguredFilters/.test(main)],
  ['Pull performs a targeted fetch followed by fast-forward-only merge', /\+refs\/heads\/\$remoteBranch:refs\/remotes\/\$remote\/\$remoteBranch/.test(main) && /"merge", "--ff-only", "--no-edit", mergeRef/.test(main)],
  ['Remote changes require approval and are revalidated after approval', /safGitApproval\("Fetch SAF Git remote"/.test(main) && /safGitApproval\("Pull SAF Git changes/.test(main) && /safGitApproval\("Push SAF Git commit/.test(main) && /currentUrls == approvedUrls/.test(main)],
  ['Multi-step pull and push sequences hold one workspace-scoped reentrant lock', /withSelectedWorkspaceWriteLock/.test(bridge) && /lock\.tryLock\(\)/.test(bridge) && /lock\.unlock\(\)/.test(bridge)],
  ['Remote transport disables hooks/fsmonitor, enforces HTTPS TLS or strict SSH host keys, and blocks redirects/submodule pushes/signing', /core\.hooksPath=\/dev\/null/.test(bridge) && /core\.fsmonitor=false/.test(bridge) && /http\.sslVerify=true/.test(bridge) && /http\.followRedirects=false/.test(bridge) && /protocol\.allow=never/.test(bridge) && /protocol\.https\.allow=always/.test(bridge) && /StrictHostKeyChecking=yes/.test(bridge) && /push\.recurseSubmodules=no/.test(bridge) && /push\.gpgSign=false/.test(bridge)],
  ['Each approved remote URL receives URL-scoped TLS and redirect overrides because Git gives URL-specific settings precedence', /remoteUrlSecurityConfig/.test(policy) && /http\.\$url\.sslVerify=true/.test(policy) && /http\.\$url\.followRedirects=false/.test(policy) && /commandArgs\.addAll\(urlSecurityArgs\)/.test(bridge)],
  ['Fetch and push require approved effective HTTPS or SSH URLs and pass the exact list into transport', /command in setOf\("fetch", "push"\) && transportKind == null/.test(bridge) && /remoteTransportUrls/.test(main) && /AndroidTermuxGit\.Kind\.WRITE, 120_000, true, currentUrls/.test(main)],
  ['Remote transport resets custom credential helpers and uses only Termux built-in credential store', /credential\.helper=/.test(bridge) && /credential\.helper=store/.test(bridge) && /credential\.interactive=false/.test(bridge)],
  ['Fetch and push cannot run through an unguarded bridge invocation', /command in setOf\("fetch", "push"\) && transportKind == null/.test(bridge) && /networkTransport = remoteTransport && transportKind != null/.test(bridge)],
  ['SAF UI documents Termux private plaintext credential storage and SSH host-key requirements; local token flow remains separate', /safWorkspace = !!\(B\.info && B\.info\.safWorkspace\)/.test(ui) && /\.git-credentials/.test(ui) && /plaintext in Termux private storage/.test(ui) && /known_hosts/.test(ui) && /token = await ctxAsk/.test(ui)],
  ['Local JGit HTTPS credential flow remains available for app-private workspace', /private fun localGitCredentials\(body: JSONObject\)/.test(main) && /git\.fetch\(\)/.test(main) && /git\.pull\(\)/.test(main) && /git\.push\(\)/.test(main)],
  ['Android package version advanced to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} SAF remote Git source checks passed`);
process.exitCode = failed ? 1 : 0;
