'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const bridge = read('app/src/main/java/com/codespace/android/AndroidTermuxGit.kt');
const policy = read('app/src/main/java/com/codespace/android/TermuxGitPolicy.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const ui = read('app/src/main/assets/codespace-web/js/app.js');
const gradle = read('app/build.gradle');
const checks = [
  ['SSH is an explicit second guarded transport, never a fallback for invalid mixed URLs', /remoteTransportKind/.test(policy) && /urls\.all \{ isSafeSshRemoteUrl/.test(policy) && /remoteTransportUrls\.isNotEmpty\(\) && transportKind == null/.test(bridge)],
  ['Only constrained scp-style and ssh:// URL forms are accepted', /fun sshEndpoint/.test(policy) && /fun isSafeSshRemoteUrl/.test(policy) && /rawUserInfo\.contains\('\:'\)/.test(policy) && /isSafeSshRepoPath/.test(policy)],
  ['SSH URL parser rejects passwords, unsafe hosts, encoded paths and traversal', /uri\.rawQuery != null/.test(policy) && /uri\.rawFragment != null/.test(policy) && /uri\.rawPath\.contains\('%'\)/.test(policy) && /parts\.all \{ it\.isNotBlank\(\) && it != "\." && it != "\.\." \}/.test(policy)],
  ['SSH known_hosts lookup supports hashed host entries and non-default ports', /ssh-keygen/.test(bridge) && /sshKnownHostsLookupKeys/.test(policy) && /\[\$host\]:\$port/.test(policy)],
  ['SSH host keys are checked before fetch, pull and push; no automatic trust-on-first-use', (main.match(/safGitVerifyRemoteTransport\(currentUrls\)/g) || []).length === 3 && /StrictHostKeyChecking=yes/.test(bridge) && /UpdateHostKeys=no/.test(bridge) && /SSH_HOST_KEY_NOT_PINNED/.test(bridge)],
  ['OpenSSH ignores user ssh_config, known-hosts is explicit and global host file is disabled', /-F \/dev\/null/.test(bridge) && /UserKnownHostsFile=\/data\/data\/com\.termux\/files\/home\/\.ssh\/known_hosts/.test(bridge) && /GlobalKnownHostsFile=\/dev\/null/.test(bridge)],
  ['SSH authentication is non-interactive public-key only; no password/keyboard-interactive prompt', /BatchMode=yes/.test(bridge) && /PreferredAuthentications=publickey/.test(bridge) && /PasswordAuthentication=no/.test(bridge) && /KbdInteractiveAuthentication=no/.test(bridge)],
  ['Proxy commands, jump hosts, agent forwarding and TTY are disabled', /ProxyCommand=none/.test(bridge) && /ProxyJump=none/.test(bridge) && /ForwardAgent=no/.test(bridge) && /RequestTTY=no/.test(bridge)],
  ['SSH transport uses a fixed SSH command without interpolating remote URLs or workspace input', /core\.sshCommand=\$TERMUX_SSH_COMMAND/.test(bridge) && !/core\.sshCommand=\$\{/.test(bridge)],
  ['Termux env wrapper removes injected SSH/Git config variables before guarded network Git', /TERMUX_ENV_PATH/.test(bridge) && /GIT_SSH_COMMAND/.test(bridge) && /GIT_EXEC_PATH/.test(bridge) && /GIT_CONFIG_PARAMETERS/.test(bridge) && /GIT_ALLOW_PROTOCOL=\$transportKind/.test(bridge)],
  ['Network protocol is restricted to the selected SSH or HTTPS scheme', /protocol\.ssh\.allow=always/.test(bridge) && /protocol\.https\.allow=never/.test(bridge) && /protocol\.https\.allow=always/.test(bridge) && /GIT_ALLOW_PROTOCOL=\$transportKind/.test(bridge)],
  ['Remote upload-pack/receive-pack commands are pinned to Git defaults', /remote\.\$remote\.uploadpack=git-upload-pack/.test(bridge) && /remote\.\$remote\.receivepack=git-receive-pack/.test(bridge)],
  ['Git remote add accepts safe SSH endpoints while rejecting embedded secrets', /isSafeRemoteUrl\(url\)/.test(main) && /Do not put passwords or tokens in the URL/.test(main)],
  ['SSH remote entry is offered only for SAF; app-private Local Git remains HTTPS-only', /safWorkspace \? 'Git remote URL \(HTTPS or SSH\)' : 'Git remote URL \(HTTPS\)'/.test(ui) && /localGitRequireHttpsRemote/.test(main) && /No remote configured\. Add an HTTPS remote/.test(ui)],
  ['Fetch, pull and push preserve approval, effective URL rechecks and workspace lock', /withSelectedWorkspaceWriteLock/.test(main) && /currentUrls == approvedUrls/.test(main) && /safGitApproval\("Fetch SAF Git remote"/.test(main) && /safGitApproval\("Pull SAF Git changes/.test(main) && /safGitApproval\("Push SAF Git commit/.test(main)],
  ['SAF UI explains SSH key and host-key preparation without collecting private keys', /Termux OpenSSH keys/.test(ui) && /known_hosts/.test(ui) && /never accepted automatically/.test(ui) && /Git remote URL \(HTTPS or SSH\)/.test(ui)],
  ['HTTPS credential-store behavior remains documented and separate', /\.git-credentials/.test(ui) && /plaintext in Termux private storage/.test(ui) && /credential\.helper=store/.test(bridge)],
  ['Android package version advanced to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} SAF SSH Git source checks passed`);
process.exitCode = failed ? 1 : 0;
