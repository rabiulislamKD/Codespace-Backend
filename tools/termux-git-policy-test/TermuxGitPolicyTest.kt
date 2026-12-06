package com.codespace.android

import java.io.File
import java.nio.file.Files

/**
 * Plain-JVM test harness for the pure TermuxGitPolicy used by the SAF Termux Git bridge.
 * It deliberately does not need Android, JUnit or an emulator.
 *
 * Compile with the same Kotlin compiler used by the Android build:
 *   kotlinc TermuxGitPolicy.kt TermuxGitPolicyTest.kt -include-runtime -d test.jar
 *   java -jar test.jar
 */
private var passed = 0
private var failed = 0

private fun check(name: String, condition: Boolean, detail: String = "") {
    if (condition) {
        passed++
        println("PASS  $name")
    } else {
        failed++
        println("FAIL  $name${if (detail.isBlank()) "" else " :: $detail"}")
    }
}

private fun valid(args: List<String>, kind: TermuxGitPolicy.Kind = TermuxGitPolicy.Kind.READ): Boolean =
    TermuxGitPolicy.validateArgs(args, kind) != null

private fun invalid(args: List<String>, kind: TermuxGitPolicy.Kind = TermuxGitPolicy.Kind.READ): Boolean =
    TermuxGitPolicy.validateArgs(args, kind) == null

private fun tempDir(prefix: String): File =
    Files.createTempDirectory(prefix).toFile().canonicalFile

private fun deleteTree(file: File) {
    try { file.deleteRecursively() } catch (_: Throwable) {}
}

fun main() {
    // Read-only allowlist and normal read operations.
    check("read status --porcelain --branch", valid(listOf("status", "--porcelain=v1", "--branch")))
    check("read diff --cached with path", valid(listOf("diff", "--cached", "--no-color", "--", "src/Main.kt")))
    check("read log with bounded format", valid(listOf("log", "--max-count=15", "--format=%h%x1f%s%x1f%an%x1f%ct")))
    check("read show HEAD", valid(listOf("show", "--no-color", "--format=%H", "HEAD")))
    check("read branch list", valid(listOf("branch", "--list", "--format=%(refname:short)")))
    check("read remote -v", valid(listOf("remote", "-v")))
    check("read remote effective fetch URLs", valid(listOf("remote", "get-url", "--all", "origin")))
    check("read remote effective push URLs", valid(listOf("remote", "get-url", "--push", "--all", "origin")))
    check("read exact Git filter configuration inventory", valid(listOf("config", "--name-only", "--get-regexp", "^filter\\..*\\.(clean|smudge|process)$")))
    check("read rev-parse top level", valid(listOf("rev-parse", "--show-toplevel")))
    check("read branch deletion rejected", invalid(listOf("branch", "-d", "main")))
    check("write status rejected", invalid(listOf("status"), TermuxGitPolicy.Kind.WRITE))

    // Approved write operations.
    check("write init", valid(listOf("init"), TermuxGitPolicy.Kind.WRITE))
    check("write init initial branch", valid(listOf("init", "-b", "main"), TermuxGitPolicy.Kind.WRITE))
    check("write add all", valid(listOf("add", "-A"), TermuxGitPolicy.Kind.WRITE))
    check("write add paths", valid(listOf("add", "--", "src", "README.md"), TermuxGitPolicy.Kind.WRITE))
    check("write restore staged", valid(listOf("restore", "--staged", "--", "src/Main.kt"), TermuxGitPolicy.Kind.WRITE))
    check("write restore worktree", valid(listOf("restore", "--worktree", "--", "src/Main.kt"), TermuxGitPolicy.Kind.WRITE))
    check("write commit message starting with dash", valid(listOf("commit", "-m", "-fix parser"), TermuxGitPolicy.Kind.WRITE))
    check("write switch create", valid(listOf("switch", "-c", "feature/x"), TermuxGitPolicy.Kind.WRITE))
    check("write branch delete merged", valid(listOf("branch", "-d", "feature/x"), TermuxGitPolicy.Kind.WRITE))
    check("write merge", valid(listOf("merge", "--no-edit", "main"), TermuxGitPolicy.Kind.WRITE))
    check("write approved SAF fetch updates remote-tracking refs only", valid(listOf("fetch", "--no-tags", "--no-recurse-submodules", "origin", "+refs/heads/*:refs/remotes/origin/*"), TermuxGitPolicy.Kind.WRITE))
    check("write approved SAF fetch supports a branch with a slash", valid(listOf("fetch", "--no-tags", "--no-recurse-submodules", "origin", "+refs/heads/feature/ui:refs/remotes/origin/feature/ui"), TermuxGitPolicy.Kind.WRITE))
    check("write approved SAF non-force explicit branch push", valid(listOf("push", "--porcelain", "--no-follow-tags", "origin", "refs/heads/main:refs/heads/release"), TermuxGitPolicy.Kind.WRITE))
    check("write branch upstream points only at a remote tracking ref", valid(listOf("branch", "--set-upstream-to=origin/release", "main"), TermuxGitPolicy.Kind.WRITE))
    check("write reset soft", valid(listOf("reset", "--soft", "HEAD~1"), TermuxGitPolicy.Kind.WRITE))
    check("write reset mixed", valid(listOf("reset", "--mixed", "HEAD"), TermuxGitPolicy.Kind.WRITE))
    check("reject unknown clean operation", invalid(listOf("clean", "-fdx"), TermuxGitPolicy.Kind.WRITE))

    // Dangerous/destructive operations and shell escapes.
    check("reject hard reset", invalid(listOf("reset", "--hard", "HEAD"), TermuxGitPolicy.Kind.WRITE))
    check("reject clean", invalid(listOf("clean", "-fdx"), TermuxGitPolicy.Kind.WRITE))
    check("reject push without explicit refspec", invalid(listOf("push", "origin", "main"), TermuxGitPolicy.Kind.WRITE))
    check("reject force push", invalid(listOf("push", "--force", "origin", "refs/heads/main:refs/heads/main"), TermuxGitPolicy.Kind.WRITE))
    check("reject push of arbitrary refspec", invalid(listOf("push", "--porcelain", "--no-follow-tags", "origin", "+refs/heads/main:refs/heads/main"), TermuxGitPolicy.Kind.WRITE))
    check("reject multiple push refspecs", invalid(listOf("push", "--porcelain", "--no-follow-tags", "origin", "refs/heads/main:refs/heads/main", "refs/tags/v1:refs/tags/v1"), TermuxGitPolicy.Kind.WRITE))
    check("reject fetch without remote tracking refspec", invalid(listOf("fetch", "--no-tags", "--no-recurse-submodules", "origin"), TermuxGitPolicy.Kind.WRITE))
    check("reject fetch with upload-pack command", invalid(listOf("fetch", "--no-tags", "--no-recurse-submodules", "origin", "--upload-pack=/tmp/evil", "+refs/heads/*:refs/remotes/origin/*"), TermuxGitPolicy.Kind.WRITE))
    check("reject fetch refspec targeting local branch", invalid(listOf("fetch", "--no-tags", "--no-recurse-submodules", "origin", "+refs/heads/*:refs/heads/*"), TermuxGitPolicy.Kind.WRITE))
    check("reject fetch prune option", invalid(listOf("fetch", "--prune", "--no-recurse-submodules", "origin", "+refs/heads/*:refs/remotes/origin/*"), TermuxGitPolicy.Kind.WRITE))
    check("reject pull", invalid(listOf("pull", "origin", "main"), TermuxGitPolicy.Kind.WRITE))
    check("reject arbitrary -c config", invalid(listOf("commit", "-c", "user.name=x", "-m", "x"), TermuxGitPolicy.Kind.WRITE))
    check("reject exec-path injection", invalid(listOf("status", "--exec-path=/tmp"), TermuxGitPolicy.Kind.READ))
    check("reject upload-pack injection", invalid(listOf("fetch", "--upload-pack=/tmp/x"), TermuxGitPolicy.Kind.WRITE))
    check("reject git-dir override", invalid(listOf("status", "--git-dir=/tmp/x"), TermuxGitPolicy.Kind.READ))
    check("reject work-tree override", invalid(listOf("status", "--work-tree=/tmp/x"), TermuxGitPolicy.Kind.READ))
    check("reject NUL argument", invalid(listOf("status", "bad\u0000arg")))
    check("reject newline argument", invalid(listOf("status", "bad\narg")))
    check("reject oversize commit message", invalid(listOf("commit", "-m", "x".repeat(501)), TermuxGitPolicy.Kind.WRITE))

    // Path traversal and pathspec magic.
    check("reject absolute path", invalid(listOf("diff", "--", "/etc/passwd")))
    check("reject parent traversal", invalid(listOf("add", "--", "../outside.txt")))
    check("reject nested traversal", invalid(listOf("add", "--", "src/../../outside.txt")))
    check("reject .git path", invalid(listOf("add", "--", ".git/config")))
    check("reject pathspec magic", invalid(listOf("add", "--", ":/outside")))
    check("reject root path for restore", invalid(listOf("restore", "--staged", "--", "."), TermuxGitPolicy.Kind.WRITE))
    check("allow root path for add", valid(listOf("add", "--", "."), TermuxGitPolicy.Kind.WRITE))

    // SSH URL parsing, transport selection and strict known_hosts key lookup names.
    check("accept GitHub scp-style SSH remote", TermuxGitPolicy.isSafeSshRemoteUrl("git@github.com:owner/repo.git"))
    check("accept ssh URI with explicit non-default port", TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com:2222/team/repo.git"))
    check("accept ssh URI with default port", TermuxGitPolicy.isSafeSshRemoteUrl("ssh://deploy@code.example.org/project/repo.git"))
    check("reject SSH password in URI user-info", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git:secret@git.example.com/team/repo.git"))
    check("reject SSH URL query", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com/team/repo.git?token=x"))
    check("reject SSH URL fragment", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com/team/repo.git#branch"))
    check("reject SSH host injection characters", !TermuxGitPolicy.isSafeSshRemoteUrl("git@git.example.com;evil:team/repo.git"))
    check("reject SSH port outside range", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com:70000/team/repo.git"))
    check("reject SSH repository path traversal", !TermuxGitPolicy.isSafeSshRemoteUrl("git@git.example.com:team/../outside.git"))
    check("reject SSH percent-encoded repository paths", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com/team/%2e%2e/outside.git"))
    check("reject SSH shell metacharacters in scp repository path", !TermuxGitPolicy.isSafeSshRemoteUrl("git@git.example.com:team/repo;id.git"))
    check("reject SSH port zero", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com:0/team/repo.git"))
    check("reject SSH port above 65535", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@git.example.com:65536/team/repo.git"))
    check("reject IPv6 literal SSH endpoints", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git@[2001:db8::1]/team/repo.git"))
    check("reject malformed DNS host labels", !TermuxGitPolicy.isSafeSshRemoteUrl("git@bad..host:team/repo.git"))
    check("reject SSH URL missing username", !TermuxGitPolicy.isSafeSshRemoteUrl("ssh://git.example.com/team/repo.git"))
    check("select HTTPS for all HTTPS URLs", TermuxGitPolicy.remoteTransportKind(listOf("https://github.com/a/b.git", "https://mirror.example/a/b.git")) == "https")
    check("select SSH for all SSH URLs", TermuxGitPolicy.remoteTransportKind(listOf("git@github.com:a/b.git", "ssh://git@git.example.com/a/b.git")) == "ssh")
    check("reject mixed HTTPS and SSH URLs", TermuxGitPolicy.remoteTransportKind(listOf("https://github.com/a/b.git", "git@github.com:a/b.git")) == null)
    check("reject unsafe effective transport URL", TermuxGitPolicy.remoteTransportKind(listOf("file:///tmp/repo.git")) == null)
    check("default-port known_hosts lookup key uses plain hostname", TermuxGitPolicy.sshEndpoint("git@github.com:owner/repo.git")?.knownHostsLookupKey() == "github.com")
    check("non-default-port known_hosts lookup key is bracketed", TermuxGitPolicy.sshEndpoint("ssh://git@git.example.com:2222/team/repo.git")?.knownHostsLookupKey() == "[git.example.com]:2222")
    check("known_hosts lookup keys deduplicate repeated hosts", TermuxGitPolicy.sshKnownHostsLookupKeys(listOf("git@github.com:a/b.git", "git@github.com:c/d.git")) == listOf("github.com"))
    check("known_hosts lookup rejects mixed transport", TermuxGitPolicy.sshKnownHostsLookupKeys(listOf("https://github.com/a/b.git", "git@github.com:a/b.git")) == null)

    // Reference and remote validation.
    check("accept HEAD~2", TermuxGitPolicy.isSafeCommitish("HEAD~2"))
    check("reject dash ref", !TermuxGitPolicy.isSafeRefName("-main"))
    check("reject double-dot ref", !TermuxGitPolicy.isSafeRefName("a..b"))
    check("reject reflog ref", !TermuxGitPolicy.isSafeRefName("a@{1}"))
    check("reject lock ref", !TermuxGitPolicy.isSafeRefName("main.lock"))
    check("accept clean HTTPS remote", TermuxGitPolicy.isSafeRemoteUrl("https://github.com/owner/repo.git"))
    check("accept GitHub SSH remote", TermuxGitPolicy.isSafeRemoteUrl("git@github.com:owner/repo.git"))
    check("reject token in remote URL", !TermuxGitPolicy.isSafeRemoteUrl("https://user:token@github.com/owner/repo.git"))
    check("reject HTTP remote", !TermuxGitPolicy.isSafeRemoteUrl("http://github.com/owner/repo.git"))
    check("reject SSH remote for HTTPS network operation", !TermuxGitPolicy.isSafeHttpsRemoteUrl("git@github.com:owner/repo.git"))
    check("reject URL rewrite to file protocol", !TermuxGitPolicy.isSafeHttpsRemoteUrl("file:///tmp/repo.git"))
    check("reject HTTPS remote query string", !TermuxGitPolicy.isSafeHttpsRemoteUrl("https://github.com/owner/repo.git?token=abc"))
    val scopedHttp = TermuxGitPolicy.remoteUrlSecurityConfig(listOf("https://github.com/owner/repo.git"))
    check("create URL-scoped TLS verification override", scopedHttp?.contains("http.https://github.com/owner/repo.git.sslVerify=true") == true)
    check("create URL-scoped redirect prohibition", scopedHttp?.contains("http.https://github.com/owner/repo.git.followRedirects=false") == true)
    check("reject non-HTTPS URL in transport override builder", TermuxGitPolicy.remoteUrlSecurityConfig(listOf("file:///tmp/repo.git")) == null)
    check("cap URL-scoped transport overrides at ten URLs", TermuxGitPolicy.remoteUrlSecurityConfig(List(11) { "https://host$it.example/repo.git" }) == null)
    check("reject invalid remote name with slash", !TermuxGitPolicy.isSafeRemoteName("origin/other"))
    check("allow linked worktree metadata on the same primary shared-storage volume", TermuxGitPolicy.isSameSharedStorageVolume("/storage/emulated/0/project/worktree", "/storage/emulated/0/project/.git"))
    check("allow linked worktree metadata on the same removable-storage volume", TermuxGitPolicy.isSameSharedStorageVolume("/storage/ABCD-1234/project/worktree", "/storage/ABCD-1234/project/.git"))
    check("reject linked worktree metadata on another shared-storage volume", !TermuxGitPolicy.isSameSharedStorageVolume("/storage/emulated/0/project/worktree", "/storage/ABCD-1234/project/.git"))
    check("reject linked worktree metadata outside shared storage", !TermuxGitPolicy.isSameSharedStorageVolume("/storage/emulated/0/project/worktree", "/data/user/0/com.codespace/.git"))

    // Repository root detection.
    val standard = tempDir("cs-git-standard-")
    try {
        File(standard, ".git").mkdirs()
        val state = TermuxGitPolicy.repoState(standard)
        check("detect standard repository", state.isRepo && state.root == standard.path)
    } finally { deleteTree(standard) }

    val missing = tempDir("cs-git-missing-")
    try {
        val state = TermuxGitPolicy.repoState(missing)
        check("detect missing repository without auto-init", !state.isRepo && state.error.isBlank())
    } finally { deleteTree(missing) }

    val ancestor = tempDir("cs-git-ancestor-")
    try {
        File(ancestor, ".git").mkdirs()
        val child = File(ancestor, "src").apply { mkdirs() }
        val state = TermuxGitPolicy.repoState(child)
        check("detect ambiguous ancestor repository", !state.isRepo && state.ambiguousAncestor == ancestor.path)
    } finally { deleteTree(ancestor) }

    val linkedContainer = tempDir("cs-git-linked-")
    try {
        val mainRoot = File(linkedContainer, "main repo").apply { mkdirs() }
        val common = File(mainRoot, ".git").apply { mkdirs() }
        File(common, "config").writeText("[core]\n\trepositoryformatversion = 0\n")
        File(common, "objects").mkdirs()
        File(common, "refs").mkdirs()
        val worktreesDir = File(common, "worktrees").apply { mkdirs() }
        val worktree = File(linkedContainer, "feature worktree").apply { mkdirs() }
        val privateGitDir = File(worktreesDir, "feature").apply { mkdirs() }
        val dotGit = File(worktree, ".git")
        dotGit.writeText("gitdir: ${privateGitDir.absolutePath}\n")
        File(privateGitDir, "commondir").writeText("../..\n")
        File(privateGitDir, "gitdir").writeText("${dotGit.absolutePath}\n")
        File(privateGitDir, "HEAD").writeText("ref: refs/heads/feature\n")

        val state = TermuxGitPolicy.repoState(worktree)
        check("accept standard linked worktree metadata", state.isRepo && state.isLinkedWorktree && state.error.isBlank())
        check("linked worktree exposes per-worktree gitdir", state.gitDir == privateGitDir.canonicalPath)
        check("linked worktree resolves common repository gitdir", state.commonDir == common.canonicalPath)

        val secondWorktree = File(linkedContainer, "second feature worktree").apply { mkdirs() }
        val secondPrivateGitDir = File(worktreesDir, "feature-two").apply { mkdirs() }
        val secondDotGit = File(secondWorktree, ".git")
        secondDotGit.writeText("gitdir: ${secondPrivateGitDir.absolutePath}\n")
        File(secondPrivateGitDir, "commondir").writeText("../..\n")
        File(secondPrivateGitDir, "gitdir").writeText("${secondDotGit.absolutePath}\n")
        File(secondPrivateGitDir, "HEAD").writeText("ref: refs/heads/feature-two\n")
        val secondState = TermuxGitPolicy.repoState(secondWorktree)
        check("recognize a second linked worktree in the same repository", secondState.isRepo && secondState.isLinkedWorktree)
        check("serialize writes across linked worktrees using one common-dir lock key",
            TermuxGitPolicy.writeLockKey(state) == TermuxGitPolicy.writeLockKey(secondState))

        val relativeWorktree = File(linkedContainer, "relative worktree").apply { mkdirs() }
        val relativeGitDir = File(worktreesDir, "relative").apply { mkdirs() }
        val relativeDotGit = File(relativeWorktree, ".git")
        relativeDotGit.writeText("gitdir: ${relativeWorktree.toPath().relativize(relativeGitDir.toPath())}\n")
        File(relativeGitDir, "commondir").writeText("../..\n")
        File(relativeGitDir, "gitdir").writeText("${relativeDotGit.absolutePath}\n")
        File(relativeGitDir, "HEAD").writeText("ref: refs/heads/relative\n")
        val relativeState = TermuxGitPolicy.repoState(relativeWorktree)
        check("accept safe relative gitdir pointer", relativeState.isRepo && relativeState.isLinkedWorktree && relativeState.commonDir == common.canonicalPath)

        File(privateGitDir, "gitdir").writeText("${File(linkedContainer, "other/.git").absolutePath}\n")
        val mismatchedBacklink = TermuxGitPolicy.repoState(worktree)
        check("reject linked worktree with mismatched gitdir backlink", !mismatchedBacklink.isRepo && mismatchedBacklink.isLinkedWorktree && mismatchedBacklink.error.isNotBlank())
        File(privateGitDir, "gitdir").writeText("${dotGit.absolutePath}\n")

        File(privateGitDir, "commondir").writeText("../../../../../../tmp\n")
        val escapedCommon = TermuxGitPolicy.repoState(worktree)
        check("reject linked worktree with escaped commondir", !escapedCommon.isRepo && escapedCommon.error.isNotBlank())
        File(privateGitDir, "commondir").writeText("../..\n")

        val invalid = File(linkedContainer, "invalid pointer").apply { mkdirs() }
        File(invalid, ".git").writeText("gitdir: /tmp/unrelated\n")
        val invalidState = TermuxGitPolicy.repoState(invalid)
        check("reject arbitrary .git-file redirection", !invalidState.isRepo && invalidState.isLinkedWorktree)

        val symlinkWorktree = File(linkedContainer, "symlink worktree").apply { mkdirs() }
        val symlinkTargetDir = File(worktreesDir, "symlink-target").apply { mkdirs() }
        val symlinkGitDir = File(worktreesDir, "symlink-alias")
        val symlinkDotGit = File(symlinkWorktree, ".git")
        try {
            File(symlinkTargetDir, "commondir").writeText("../..\n")
            File(symlinkTargetDir, "gitdir").writeText("${symlinkDotGit.absolutePath}\n")
            File(symlinkTargetDir, "HEAD").writeText("ref: refs/heads/symlink\n")
            Files.createSymbolicLink(symlinkGitDir.toPath(), symlinkTargetDir.toPath())
            symlinkDotGit.writeText("gitdir: ${symlinkGitDir.absolutePath}\n")
            val symlinkState = TermuxGitPolicy.repoState(symlinkWorktree)
            check("reject symlinked linked-worktree gitdir pointer", !symlinkState.isRepo && symlinkState.isLinkedWorktree)
        } catch (_: UnsupportedOperationException) {
            check("symlink linked-worktree test unsupported by filesystem", true)
        } catch (_: java.nio.file.FileSystemException) {
            check("symlink linked-worktree test unsupported by filesystem", true)
        }
    } finally { deleteTree(linkedContainer) }

    val nested = tempDir("cs-git-nested-")
    try {
        File(nested, ".git").mkdirs()
        File(nested, "vendor/lib/.git").mkdirs()
        val state = TermuxGitPolicy.repoState(nested)
        check("detect nested repository", state.isRepo && state.nestedRepositories.any { it.endsWith("vendor/lib") })
    } finally { deleteTree(nested) }

    println("\nPASS=$passed FAIL=$failed")
    if (failed > 0) System.exit(1)
}
