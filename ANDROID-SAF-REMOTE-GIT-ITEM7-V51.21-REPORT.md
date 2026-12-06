# CodeSpace Android — Item 7 SAF Remote Git Report

**Source release:** `3.19.1-android-v51.21`  
**Android versionCode:** `31891`  
**Baseline:** `CodeSpace-Android-Item7-SAF-MCP-stdio-v51.20.zip`  
**Scope:** SAF remote Git fetch, pull and push through the existing Termux Git bridge.

## Result

Item 7 remote Git support is **partially implemented** for SAF workspaces. The bridge uses the selected live shared-storage path through Termux Git; it does not treat the app-private SAF execution mirror as a Git repository. No Git library or runtime dependency was added.

## Changes

### Remote endpoint and transport controls

- Fetch and push URLs are obtained through Git's `remote get-url --all` and `remote get-url --push --all` commands, so Git's `insteadOf`/push URL rewrites are expanded before approval.
- All effective URLs must be HTTPS, have a host and path, and contain no embedded user-info, query string or fragment. The list is bounded to ten URLs. SSH, HTTP, `file:` and any other effective protocol are rejected for network operations.
- User approval displays the effective URLs. The URLs and SAF tree identity/path are rechecked after approval and again while a per-workspace write lock is held.
- Git command arguments remain separate argv elements; no shell command is assembled.
- Remote transport disables repository hooks and fsmonitor, forces TLS verification, disables HTTP redirects, restricts Git protocols to HTTPS, and resets external credential helpers. The built-in Git `store` helper is the only helper left enabled.
- A second security review found that Git URL-specific `http.*` config can override generic `-c http.*` settings. The bridge now adds `http.<effective-url>.sslVerify=true` and `http.<effective-url>.followRedirects=false` command-line config for every validated URL. A targeted Git config test confirms these URL-scoped command-line values override conflicting repository-level values.
- Push recursion into submodules and push signing are disabled. Fetch does not recurse into submodules and does not fetch tags.

### Fetch

- Fetch requires explicit approval.
- The accepted refspec updates remote-tracking branch refs only (`refs/remotes/<remote>/*`). It does not update local branches, prune refs or fetch tags.
- The fetch operation is locked to the originally approved SAF workspace and rechecks effective URLs before execution.

### Pull

- Pull requires a named, non-detached branch, a pre-existing commit, a clean tree (including no untracked files), and no configured clean/smudge/process filters.
- The filter inventory is checked before approval and rechecked under the write lock. This avoids invoking configured external checkout filters during fast-forward checkout.
- Pull fetches only the selected remote branch to its remote-tracking ref, then uses `merge --ff-only --no-edit`. No merge commit or conflict resolution is attempted.
- The selected SAF tree identity/path, URL list, branch, HEAD and cleanliness are rechecked under one reentrant per-workspace lock. Branch and cleanliness are checked again after fetch immediately before merge.
- Upstream tracking is set after the merge on a best-effort basis; the response reports whether this succeeded.

### Push

- Push requires an existing commit, a named branch, explicit approval, and stable workspace identity, effective push URLs, branch and HEAD after approval.
- Only one explicit local branch-to-remote branch refspec is allowed. Force pushes and tag pushes are not enabled.
- Push sends committed history only; uncommitted working-tree content is not included. Recursive submodule pushes and signed push certificates are disabled.
- Upstream tracking is configured best-effort after a successful push.

### Existing Local workspace path

The app-private Local workspace keeps its existing JGit HTTPS credential flow. SAF operations do not ask for or forward a CodeSpace token. Private SAF remotes need credentials already stored through Termux's built-in `~/.git-credentials` file. The UI warns that this credential file is plaintext in Termux private storage. Users should not store tokens they cannot accept being stored there.

## Independent second review

Reviewed the implementation separately for:

1. Command allowlist, remote-name/refname validation and exact fetch/push refspecs.
2. Effective fetch and push URL expansion, URL rewrite rejection, HTTPS-only transport and URL-specific TLS/redirect precedence.
3. Hook, fsmonitor, credential-helper, submodule and push-signing controls.
4. Approval before writes and revalidation of tree identity, URL list, branch and HEAD after approval.
5. Pull clean-tree/filter requirements, fast-forward-only behavior and pre-merge rechecks.
6. Lock ownership and reentrant nested Git writes; Local JGit dispatch remains separate.
7. JavaScript bundle syntax and canonical/Android bundle parity.

No duplicate Git engine or external dependency was introduced.

## Verification results

| Check | Result |
|---|---:|
| Root `verify-*.cjs` scripts | **54/54 passed** |
| New SAF remote Git source verifier | **17/17 passed** |
| Pure-JVM `TermuxGitPolicy` harness | **77 passed, 0 failed** |
| Android WebView app bundle `node --check` | Passed |
| Canonical app bundle `node --check` | Passed |
| Canonical and Android app bundles | Byte-identical |
| Git URL-scoped security override smoke test | Passed |
| Local bare-repository fetch / FF merge / upstream / explicit push syntax smoke | Passed |

The URL-scoped smoke test deliberately set repository config to `sslVerify=false` and `followRedirects=true`, then verified the command-line URL-scoped overrides resolved to `true` and `false`, respectively. The local bare-repository smoke test exercises Git command shape and refspec syntax only; it does not validate HTTPS networking or Android Termux execution.

## Remaining limitations and risks

- **SSH remote fetch/pull/push is not included.** GitHub SSH remote text may be added, but SAF network operations reject SSH until the separate SSH-key/host-verification work item is implemented.
- Linked Git worktrees remain unsupported by the SAF bridge. It detects a `.git` file and refuses the repository rather than following it.
- Private repository credentials rely on Termux's plaintext `~/.git-credentials` store. CodeSpace does not encrypt, manage or validate that file.
- The bridge runs using Termux's Android app identity and its shared-storage access. It is not a hardened OS-level sandbox.
- The CodeSpace write lock is in-process only. Other Termux processes or external applications can modify the shared Git working tree outside that lock. Rechecks reduce but cannot eliminate external races.
- Providers that do not expose a real shared-storage POSIX path remain unsupported for Termux Git; the app-private execution mirror is not used.
- No live HTTPS public/private remote was contacted. No physical Android device, SAF storage provider, Termux credential store, Android SDK or Gradle build was available for validation.

## Build and device status

This package has passed source-level verifiers and the pure-JVM Git-policy harness. Android-specific Kotlin compilation, Gradle/APK build, emulator tests and physical-device acceptance were **not performed**. This is an updated source package, not a verified APK or a device-certified release.
