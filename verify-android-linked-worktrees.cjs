'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const policy = read('app/src/main/java/com/codespace/android/TermuxGitPolicy.kt');
const bridge = read('app/src/main/java/com/codespace/android/AndroidTermuxGit.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const gradle = read('app/build.gradle');
const tests = read('tools/termux-git-policy-test/TermuxGitPolicyTest.kt');
const checks = [
  ['linked worktree .git files are validated instead of unconditionally rejected', /if \(git\.isFile && !Files\.isSymbolicLink/.test(policy) && /resolveLinkedWorktreeMetadata/.test(policy) && /isLinkedWorktree/.test(policy)],
  ['the .git file must be a bounded single-line gitdir pointer', /Files\.size\(gitFile\.toPath\(\)\) !in 1L\.\.4096L/.test(policy) && /gitdir: \(\[\^\\\\r\\\\n\]\+\)/.test(policy)],
  ['the private gitdir must be under the common repository worktrees directory', /worktreesDir\.name != "worktrees"/.test(policy) && /gitDir\.parentFile\?\.canonicalFile != File\(commonDir, "worktrees"\)\.canonicalFile/.test(policy)],
  ['the linked gitdir backlink must point to the selected worktree .git file', /val backLinkFile = File\(gitDir, "gitdir"\)/.test(policy) && /resolvedBackLink != expectedBackLink/.test(policy)],
  ['the commondir pointer must resolve to the inferred main .git directory', /val commondirFile = File\(gitDir, "commondir"\)/.test(policy) && /resolvedCommon != commonDir/.test(policy)],
  ['symlinked git metadata and metadata components are rejected', /git\.isFile && !Files\.isSymbolicLink\(git\.toPath\(\)\)/.test(policy) && /hasNoSymlinkPathComponents/.test(policy) && /Files\.isSymbolicLink\(commonWorktreesDir\.toPath\(\)\)/.test(policy)],
  ['metadata must include the normal common repository config, objects, refs and worktrees directories', /configFile\.isFile/.test(policy) && /objectsDir\.isDirectory/.test(policy) && /refsDir\.isDirectory/.test(policy) && /commonWorktreesDir\.isDirectory/.test(policy)],
  ['linked worktree metadata must stay on the same shared-storage volume', /isSameSharedStorageVolume\(file\.path, repo\.gitDir\)/.test(bridge) && /isSameSharedStorageVolume\(file\.path, repo\.commonDir\)/.test(bridge) && /fun isSameSharedStorageVolume/.test(policy)],
  ['write operations verify both private and common Git metadata directories are writable', /listOf\(repo\.gitDir, repo\.commonDir\)/.test(bridge) && /GIT_METADATA_NOT_WRITABLE/.test(bridge)],
  ['writes are serialized by common git directory across linked worktrees', /writeLockKey\(repo\)/.test(bridge) && /writeLockKey\(initialRepo\)/.test(bridge) && /fun writeLockKey/.test(policy)],
  ['the Termux bridge allows valid linked worktrees and rejects only invalid metadata', /if \(repo\.isLinkedWorktree\)/.test(bridge) && /INVALID_LINKED_WORKTREE/.test(bridge) && !/if \(repo\.isLinkedWorktree\) return/.test(bridge)],
  ['SAF status exposes linked worktree state and accepts valid metadata', /repo\.optString\("gitEntry"\) in setOf\("unsupported", "file", "directory"\)/.test(main) && /put\("isLinkedWorktree", repo\.optBoolean/.test(main)],
  ['policy regression tests cover absolute/relative pointers, backlinks, commondir escape, and symlinks', /accept safe relative gitdir pointer/.test(tests) && /mismatched gitdir backlink/.test(tests) && /escaped commondir/.test(tests) && /symlinked linked-worktree gitdir pointer/.test(tests)],
  ['policy regression tests cover same-volume and cross-volume metadata', /same primary shared-storage volume/.test(tests) && /another shared-storage volume/.test(tests) && /outside shared storage/.test(tests) && /serialize writes across linked worktrees/.test(tests)],
  ['Android package identity advances to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} linked worktree source checks passed`);
process.exitCode = failed ? 1 : 0;
