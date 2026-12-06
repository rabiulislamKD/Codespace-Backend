# Android Local Git HTTPS remotes

CodeSpace Android Local now uses the bundled JGit dependency for HTTPS remote management in the app-private workspace. The Source Control panel supports adding and removing remotes, fetching remote-tracking refs, fast-forward-only pulls, and non-force pushes of the currently checked-out branch.

## Credentials and safety
- Fetch and push URLs must both be HTTPS, with no URL user-info, query string, or fragment. Configured custom push URLs are validated before transport and displayed separately from fetch URLs. Tokens must never be embedded in either URL.
- A password/access token is passed only for the current operation through the in-app Source Control prompt. It is not written to preferences, the project, or `.git/config`; JGit's credential provider is cleared after each operation.
- Android Local asks for permission before adding/removing remotes, fetching, pulling, or pushing.
- Pull is blocked when the worktree has staged, modified, or untracked files and uses fast-forward-only semantics.
- Push is non-force and sends only the current branch's committed history. The operation reports the remote ref update status.
- The UI preserves a configured upstream branch name when it differs from the local branch name.
- Remote transport timeout is 45 seconds.

## Limitations
- Only HTTPS transport is supported. SSH keys/agents, credential caching, force push, tags, submodules, linked worktrees, and SAF-backed Git are not supported.
- Credentials are requested again for every network operation; this avoids persistent secret storage in this implementation.
- A successful source-level check is not proof of a successful Gradle build or live GitHub transport. The APK still requires Android SDK/NDK and on-device acceptance tests.
