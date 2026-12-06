# CodeSpace Android — Item 7 SAF SSH Git report (v51.22)

## Release identity

- Source release: `3.19.1-android-v51.22`
- Android `versionCode`: `31892`
- Baseline: `CodeSpace-Android-Item7-SAF-Remote-Git-v51.21.zip`
- Scope: add guarded SSH remote fetch/pull/push to the existing SAF Termux Git bridge.
- No new runtime dependency, Git engine, SSH daemon, or key-management subsystem was added.

## Existing architecture retained

The SAF Git bridge continues to execute Git against the selected repository's live shared-storage path through the already configured Termux `RUN_COMMAND` integration. It does not stage the Git repository through the app-private SAF execution mirror. The existing app-private Local workspace continues to use its separate JGit HTTPS implementation.

SSH is offered in the Git UI only while a SAF workspace is selected. The Local JGit path remains HTTPS-only.

## SSH remote validation

The transport accepts only constrained forms:

- scp-style: `git@host:owner/repository.git`
- URI: `ssh://git@host[:port]/owner/repository.git`

Effective URLs are read after Git URL rewrite expansion and revalidated after native approval. A network operation must resolve entirely to HTTPS URLs or entirely to SSH URLs; mixed transport lists are rejected. Embedded passwords, query/fragment components, unsafe hostname labels, invalid ports, encoded SSH paths, path traversal, shell metacharacters, and IPv6 literals are rejected. Non-default SSH ports use OpenSSH's `[host]:port` known-hosts lookup key form.

## Host-key verification and authentication

Before SAF SSH fetch, pull or push, CodeSpace checks that each effective endpoint already has an entry in Termux's `~/.ssh/known_hosts` using `ssh-keygen -F`. The subsequent OpenSSH invocation uses:

- `StrictHostKeyChecking=yes`
- `UpdateHostKeys=no`
- the explicit Termux user known-hosts file
- no global known-hosts file
- no automatic key acceptance or trust-on-first-use

CodeSpace does not run `ssh-keyscan`, add host keys, import private keys, copy private keys, store private keys, or collect private-key passphrases. The user must independently verify the host fingerprint against the Git provider and add it to Termux `known_hosts` before connecting. An unknown or changed key fails closed.

Authentication is non-interactive public-key authentication. Batch mode is enabled; password and keyboard-interactive authentication are disabled. OpenSSH's standard Termux identity discovery is used. A passphrase-protected key requiring an agent or prior unlock can work only when that agent is already available in the Termux `RUN_COMMAND` environment. User `ssh_config` is disabled with `-F /dev/null`; aliases and custom `IdentityFile`, `ProxyCommand`, `ProxyJump`, local command hooks, TTY prompts and agent forwarding are unsupported/disabled. IPv6 SSH endpoints are not supported by this parser.

The actual Termux installation, key identities, agent socket, host key and provider account were not available in this source environment, so those runtime interactions remain unverified.

## Transport and Git safety controls

- SSH uses one compile-time fixed OpenSSH command; URL, remote name and workspace values are not interpolated into the SSH command.
- The network Git wrapper uses Termux's fixed `env` executable, clears inherited Git transport/config/executable-path injection variables and applies a one-transport protocol allowlist.
- Git upload-pack and receive-pack are pinned to their default command names for the validated remote.
- Existing approval gates, effective URL rechecks, workspace-scoped locking, named-branch checks, pull clean-tree/filter restrictions, fast-forward-only pull, explicit branch refspecs, non-force push, and HTTPS URL-scoped TLS/redirect controls remain.
- Fetch still avoids tag fetch, pruning and recursive submodules. Push still avoids force, follow-tags, recursive submodule pushes and signing.
- SAF SSH does not introduce a second file-operation or repository implementation.

## Independent second review

A separate review covered:

1. SSH URL parsing, username/hostname/port constraints, path traversal and shell-injection characters.
2. Default and non-default known-hosts lookup keys, strict host-key behavior, and absence of auto-acceptance.
3. OpenSSH authentication and forwarding options, disabled user SSH configuration and host-key policy.
4. Fixed SSH command construction, Git argument boundaries, environment sanitization including `GIT_EXEC_PATH`, and protocol restrictions.
5. Effective URL validation and revalidation after approval, per-workspace locking and existing fetch/pull/push refspec policy.
6. Local-versus-SAF UI dispatch and preservation of the app-private Local JGit HTTPS-only path.
7. Exact parity between the canonical web bundle and the Android asset bundle.

The review found and corrected a UI regression before packaging: SSH entry is now offered only for SAF workspaces. The canonical bundle and Android asset were patched narrowly rather than running the broader web-bundle generator, which would have imported unrelated generated content.

## Source-level verification

| Check | Result |
|---|---:|
| Root `verify-*.cjs` scripts | **55/55 passed** |
| `verify-android-saf-git-remote.cjs` | **17/17 passed** |
| `verify-android-saf-git-ssh.cjs` | **18/18 passed** |
| Pure-JVM `TermuxGitPolicy` harness | **101 passed, 0 failed** |
| Focused SAF Git + Git Explorer Node tests | **24 passed, 0 failed** |
| Git source-fragment syntax check | Passed |
| Canonical bundle syntax check | Passed |
| Android asset bundle syntax check | Passed |
| Canonical bundle / Android asset byte comparison | Identical |

The 55 root verifiers were rerun from the source root after the final source and verifier adjustments. The focused Node tests and JVM policy harness were also rerun for this package.

## Validation not performed

This package has source-level verification only. The following checks were not performed:

- Android Kotlin/Gradle compilation
- APK assembly or installation
- Emulator or physical Android device testing
- OpenSSH option parsing against the device's installed Termux OpenSSH binary
- Termux `ssh -V`, `ssh-keygen -F`, actual `known_hosts` lookup or agent availability
- Live SSH connection, host fingerprint verification, or fetch/pull/push against a real public/private Git remote
- Android SAF provider interoperability or interaction with concurrent external Termux Git processes

The environment did not expose `gradle`, `adb`, Android SDK variables or a host `ssh` executable. `TermuxGitPolicy.kt` was compiled and exercised with a standalone JVM harness, but Android-dependent Kotlin classes were not compiled here. These tests do not establish APK or device correctness.

## Remaining limitations and risks

- SSH is supported only for the SAF Termux Git path; app-private Local JGit remains HTTPS-only.
- Only conventional scp-style and `ssh://` endpoints are supported. IPv6 literals and user SSH config aliases are rejected/unsupported.
- Only non-interactive public-key authentication is enabled. CodeSpace does not manage or import keys.
- A passphrase-protected key needs an already-usable Termux agent/unlock setup; this has not been device-tested.
- Users must manually verify and provision host keys into Termux `known_hosts`.
- Termux OpenSSH must already be installed. CodeSpace only detects the required binaries; it does not install or upgrade Termux packages.
- Linked Git worktrees remain unsupported by the current SAF repository detector.
- The Termux process operates with Termux's Android app identity and shared-storage permissions; it is not an OS-level sandbox. External Termux processes can still modify the live repository outside CodeSpace's in-process lock.
- The existing HTTPS credential-store mode keeps credentials in Termux's plaintext `~/.git-credentials`; this remains separate from SSH key handling.

## Conclusion

Item 7 now has source-level support for SAF HTTPS and SSH remote fetch/pull/push through the existing Termux Git bridge. SSH host trust fails closed and requires user-provisioned `known_hosts`. The work is not device-validated and should not be treated as an APK-ready release until the Android build and real Termux SSH workflow are tested. Linked worktrees remain the next Item 7 gap.
