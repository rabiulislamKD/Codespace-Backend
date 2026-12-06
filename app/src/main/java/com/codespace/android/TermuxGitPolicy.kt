package com.codespace.android

import java.io.File
import java.net.URI
import java.nio.file.Files

/**
 * Pure, testable policy for the SAF Termux Git bridge.
 *
 * This file deliberately has no Android dependencies so its command allowlist,
 * path validation and repository detection can be exercised with a plain JVM
 * test harness. Execution and approval remain in AndroidTermuxGit/MainActivity.
 */
internal object TermuxGitPolicy {
    enum class Kind { READ, WRITE }

    data class RepoState(
        val workspacePath: String,
        val isRepo: Boolean,
        val root: String,
        val gitEntry: String,
        val gitDir: String,
        val commonDir: String,
        val isLinkedWorktree: Boolean,
        val ambiguousAncestor: String,
        val nestedRepositories: List<String>,
        val error: String
    )

    private val allowedRead = setOf("status", "diff", "log", "branch", "show", "remote", "rev-parse", "config")
    private val allowedWrite = setOf("init", "add", "restore", "commit", "switch", "checkout", "merge", "reset", "branch", "remote", "fetch", "push")

    private val statusOptions = setOf(
        "--short", "--porcelain", "--porcelain=v1", "--porcelain=v2", "--branch", "-sb", "-s", "-b",
        "--untracked-files=no", "--untracked-files=normal", "--untracked-files=all", "--ignored=no"
    )
    private val diffOptions = setOf(
        "--cached", "--staged", "--name-only", "--name-status", "--stat", "--numstat", "--summary",
        "--no-color", "--no-ext-diff", "--no-textconv", "--unified=3", "--unified=5", "-U3", "-U5"
    )
    private val logPlainOptions = setOf(
        "--oneline", "--no-color", "--decorate", "--graph", "--stat", "--name-only", "--name-status",
        "-1", "-5", "-10", "-20", "-50"
    )
    private val safeFormats = setOf(
        "--format=%h%x1f%s%x1f%an%x1f%ct",
        "--format=%H",
        "--format=%(refname:short)"
    )
    private val showOptions = setOf("--no-color", "--stat", "--name-only", "--name-status")
    private val revParseOptions = setOf("--is-inside-work-tree", "--show-toplevel", "--git-dir", "--abbrev-ref")

    fun validateArgs(args: List<String>, kind: Kind): List<String>? {
        if (args.isEmpty() || args.size > 64) return null
        val cmd = args[0]
        val allowed = if (kind == Kind.READ) allowedRead else allowedWrite
        if (cmd !in allowed) return null
        for (arg in args) {
            if (arg.isEmpty() || arg.length > 4096) return null
            if (arg.any { it == '\u0000' || it == '\n' || it == '\r' }) return null
        }
        return when (cmd) {
            "status" -> validateStatus(args)
            "diff" -> validateDiff(args)
            "log" -> validateLog(args)
            "branch" -> validateBranch(args, kind)
            "show" -> validateShow(args)
            "remote" -> validateRemote(args, kind)
            "rev-parse" -> validateRevParse(args)
            "config" -> if (kind == Kind.READ) validateConfigRead(args) else null
            "fetch" -> if (kind == Kind.WRITE) validateFetch(args) else null
            "push" -> if (kind == Kind.WRITE) validatePush(args) else null
            "init" -> if (kind == Kind.WRITE) validateInit(args) else null
            "add" -> if (kind == Kind.WRITE) validateAdd(args) else null
            "restore" -> if (kind == Kind.WRITE) validateRestore(args) else null
            "commit" -> if (kind == Kind.WRITE) validateCommit(args) else null
            "switch" -> if (kind == Kind.WRITE) validateBranchSwitch(args, "switch") else null
            "checkout" -> if (kind == Kind.WRITE) validateBranchSwitch(args, "checkout") else null
            "merge" -> if (kind == Kind.WRITE) validateMerge(args) else null
            "reset" -> if (kind == Kind.WRITE) validateReset(args) else null
            else -> null
        }
    }

    private fun validateStatus(args: List<String>): List<String>? {
        if (args.size == 1) return args
        return if (args.drop(1).all { it in statusOptions }) args else null
    }

    private fun validateDiff(args: List<String>): List<String>? {
        var afterSeparator = false
        var paths = 0
        for (arg in args.drop(1)) {
            if (!afterSeparator) {
                if (arg == "--") { afterSeparator = true; continue }
                if (!arg.startsWith("-") || arg !in diffOptions) return null
            } else {
                if (!isSafePathspec(arg, allowRoot = true)) return null
                paths++
            }
        }
        if (afterSeparator && paths == 0) return null
        return args
    }

    private fun validateLog(args: List<String>): List<String>? {
        var afterSeparator = false
        var refs = 0
        var index = 1
        while (index < args.size) {
            val arg = args[index]
            if (!afterSeparator) {
                when {
                    arg == "--" -> { afterSeparator = true; index++; continue }
                    arg in logPlainOptions || arg in safeFormats -> index++
                    arg.matches(Regex("^--max-count=[0-9]{1,3}$")) -> {
                        val count = arg.substringAfter('=').toIntOrNull()
                        if (count == null || count !in 1..200) return null
                        index++
                    }
                    arg == "-n" -> {
                        val count = args.getOrNull(index + 1)?.toIntOrNull()
                        if (count == null || count !in 1..200) return null
                        index += 2
                    }
                    arg.matches(Regex("^-n[0-9]{1,3}$")) -> {
                        val count = arg.removePrefix("-n").toIntOrNull()
                        if (count == null || count !in 1..200) return null
                        index++
                    }
                    !arg.startsWith("-") && refs == 0 && isSafeCommitish(arg) -> { refs++; index++ }
                    else -> return null
                }
            } else {
                if (!isSafePathspec(arg, allowRoot = true)) return null
                index++
            }
        }
        return args
    }

    private fun validateBranch(args: List<String>, kind: Kind): List<String>? {
        if (kind == Kind.READ) {
            return if (args.drop(1).all { it in setOf("--list", "-a", "--show-current") || it in safeFormats }) args else null
        }
        return when {
            args.size == 2 && isSafeRefName(args[1]) -> args
            args.size == 3 && (args[1] == "-d" || args[1] == "--delete") && isSafeRefName(args[2]) -> args
            args.size == 3 && args[1].startsWith("--set-upstream-to=") &&
                isSafeRemoteTrackingRef(args[1].substringAfter('=')) && isSafeRefName(args[2]) -> args
            else -> null
        }
    }

    private fun validateShow(args: List<String>): List<String>? {
        var refs = 0
        var afterSeparator = false
        for (arg in args.drop(1)) {
            if (!afterSeparator) {
                when {
                    arg == "--" -> afterSeparator = true
                    arg in showOptions || arg in safeFormats -> Unit
                    !arg.startsWith("-") && refs == 0 && isSafeCommitish(arg) -> refs++
                    else -> return null
                }
            } else if (!isSafePathspec(arg, allowRoot = true)) {
                return null
            }
        }
        return args
    }

    private fun validateRemote(args: List<String>, kind: Kind): List<String>? {
        if (kind == Kind.READ) {
            return when {
                args.size == 1 -> args
                args.size == 2 && args[1] == "-v" -> args
                args.size == 4 && args[1] == "get-url" && args[2] == "--all" && isSafeRemoteName(args[3]) -> args
                args.size == 5 && args[1] == "get-url" && args[2] == "--push" && args[3] == "--all" && isSafeRemoteName(args[4]) -> args
                args.size == 3 && args[1] == "get-url" && isSafeRemoteName(args[2]) -> args
                else -> null
            }
        }
        return when {
            args.size == 4 && args[1] == "add" && isSafeRemoteName(args[2]) && isSafeRemoteUrl(args[3]) -> args
            args.size == 3 && args[1] in setOf("remove", "rm") && isSafeRemoteName(args[2]) -> args
            else -> null
        }
    }

    private fun validateRevParse(args: List<String>): List<String>? {
        if (args.size == 1) return args
        if (args.size == 2 && (args[1] in revParseOptions || isSafeCommitish(args[1]))) return args
        return null
    }

    /** Only the exact read-only filter inventory query is allowed through `git config`. */
    private fun validateConfigRead(args: List<String>): List<String>? =
        if (args.size == 4 && args[1] == "--name-only" && args[2] == "--get-regexp" &&
            args[3] == "^filter\\..*\\.(clean|smudge|process)$") args else null

    /** Fetch updates remote-tracking refs only; the forced refspec never targets local branches. */
    private fun validateFetch(args: List<String>): List<String>? {
        if (args.size != 5 || args[1] != "--no-tags" || args[2] != "--no-recurse-submodules" || !isSafeRemoteName(args[3])) return null
        val remote = args[3]
        val refspec = args[4]
        if (refspec == "+refs/heads/*:refs/remotes/$remote/*") return args
        val prefix = "+refs/heads/"
        val middle = ":refs/remotes/$remote/"
        if (!refspec.startsWith(prefix) || middle !in refspec) return null
        val branch = refspec.substring(prefix.length, refspec.indexOf(middle))
        return if (refspec == "$prefix$branch$middle$branch" && isSafeRefName(branch)) args else null
    }

    /** Push one explicit branch refspec only; force, tags, deletion and arbitrary refspecs are blocked. */
    private fun validatePush(args: List<String>): List<String>? {
        if (args.size != 5 || args[1] != "--porcelain" || args[2] != "--no-follow-tags" || !isSafeRemoteName(args[3])) return null
        val refspec = args[4]
        if (!refspec.startsWith("refs/heads/") || ":refs/heads/" !in refspec) return null
        val source = refspec.substring("refs/heads/".length, refspec.indexOf(":refs/heads/"))
        val target = refspec.substring(refspec.indexOf(":refs/heads/") + ":refs/heads/".length)
        return if (refspec == "refs/heads/$source:refs/heads/$target" && isSafeRefName(source) && isSafeRefName(target)) args else null
    }

    private fun validateInit(args: List<String>): List<String>? {
        return when {
            args.size == 1 -> args
            args.size == 3 && args[1] == "-b" && isSafeRefName(args[2]) -> args
            args.size == 2 && args[1].startsWith("--initial-branch=") && isSafeRefName(args[1].substringAfter('=')) -> args
            else -> null
        }
    }

    private fun validateAdd(args: List<String>): List<String>? {
        if (args.size == 2 && args[1] in setOf("-A", "--all", "-u", "--update")) return args
        if (args.size >= 3 && args[1] == "--") {
            return if (args.drop(2).all { isSafePathspec(it, allowRoot = true) }) args else null
        }
        return null
    }

    private fun validateRestore(args: List<String>): List<String>? {
        var separator = -1
        for (i in 1 until args.size) {
            if (args[i] == "--") { separator = i; break }
        }
        if (separator < 0 || separator == args.size - 1) return null
        val options = args.subList(1, separator)
        if (options.any { it !in setOf("--staged", "--worktree", "--source=HEAD") }) return null
        if (options.none { it == "--staged" || it == "--worktree" || it == "--source=HEAD" }) return null
        val paths = args.subList(separator + 1, args.size)
        return if (paths.all { isSafePathspec(it, allowRoot = false) }) args else null
    }

    private fun validateCommit(args: List<String>): List<String>? {
        var messageIndex = -1
        var all = false
        var index = 1
        while (index < args.size) {
            when (args[index]) {
                "-m", "--message" -> {
                    if (messageIndex >= 0 || index + 1 >= args.size) return null
                    messageIndex = index + 1
                    val message = args[index + 1]
                    if (message.isBlank() || message.length > 500) return null
                    index += 2
                }
                "-a", "--all" -> {
                    if (all) return null
                    all = true
                    index++
                }
                else -> return null
            }
        }
        return if (messageIndex > 0) args else null
    }

    private fun validateBranchSwitch(args: List<String>, command: String): List<String>? {
        val createFlags = if (command == "switch") setOf("-c", "--create") else setOf("-b", "--create")
        return when {
            args.size == 2 && isSafeRefName(args[1]) -> args
            args.size == 3 && args[1] in createFlags && isSafeRefName(args[2]) -> args
            else -> null
        }
    }

    private fun validateMerge(args: List<String>): List<String>? {
        val refs = mutableListOf<String>()
        for (arg in args.drop(1)) {
            when {
                arg in setOf("--no-ff", "--ff-only", "--no-edit") -> Unit
                !arg.startsWith("-") && refs.isEmpty() && isSafeRefName(arg) -> refs.add(arg)
                else -> return null
            }
        }
        return if (refs.size == 1) args else null
    }

    private fun validateReset(args: List<String>): List<String>? {
        if (args.any { it == "--hard" }) return null
        val separator = args.indexOf("--")
        if (separator >= 0) {
            if (separator != 1) return null
            val paths = args.drop(2)
            return if (paths.isNotEmpty() && paths.all { isSafePathspec(it, allowRoot = false) }) args else null
        }
        val remaining = args.drop(1).toMutableList()
        if (remaining.firstOrNull() in setOf("--soft", "--mixed")) remaining.removeAt(0)
        return if (remaining.size <= 1 && remaining.all { isSafeCommitish(it) }) args else null
    }

    fun isSafePathspec(raw: String, allowRoot: Boolean): Boolean {
        if (raw.isBlank() || raw.length > 1024) return false
        if (raw.any { it == '\u0000' || it == '\n' || it == '\r' }) return false
        if (raw == ".") return allowRoot
        if (raw.startsWith("/") || raw.startsWith("\\") || raw.startsWith(":") || raw.matches(Regex("^[A-Za-z]:.*"))) return false
        if (raw.contains("..")) return false
        val parts = raw.replace('\\', '/').split('/')
        if (parts.any { it.isBlank() || it == "." || it == ".." || it.equals(".git", ignoreCase = true) }) return false
        return true
    }

    fun isSafeRefName(raw: String): Boolean {
        if (raw.length !in 1..120) return false
        if (!raw.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._/-]*$"))) return false
        if (raw.contains("..") || raw.contains("//") || raw.contains("@{") || raw.endsWith(".") || raw.endsWith("/")) return false
        if (raw.endsWith(".lock")) return false
        return true
    }

    fun isSafeCommitish(raw: String): Boolean {
        if (raw == "HEAD") return true
        if (raw.matches(Regex("^[0-9a-fA-F]{4,64}$"))) return true
        if (raw.matches(Regex("^HEAD(?:[~^][0-9]{0,3}){1,4}$"))) return true
        return isSafeRefName(raw)
    }

    fun isSafeRemoteName(raw: String): Boolean =
        raw.length in 1..50 && raw.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")) && !raw.endsWith(".")

    fun isSafeRemoteTrackingRef(raw: String): Boolean {
        val parts = raw.split('/', limit = 2)
        return parts.size == 2 && isSafeRemoteName(parts[0]) && isSafeRefName(parts[1])
    }

    fun isSafeHttpsRemoteUrl(raw: String): Boolean {
        if (raw.length !in 1..2048 || raw.any { it.isISOControl() || it.isWhitespace() }) return false
        if (!raw.startsWith("https://", ignoreCase = true)) return false
        return try {
            val uri = URI(raw)
            uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null && uri.query == null && uri.fragment == null &&
                !uri.path.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * URL-scoped HTTP settings take precedence over generic http.* settings in Git.
     * Add command-line overrides for each already-expanded, approved effective remote URL.
     */
    fun remoteUrlSecurityConfig(urls: List<String>): List<String>? {
        if (urls.size > 10 || urls.any { !isSafeHttpsRemoteUrl(it) }) return null
        val args = ArrayList<String>(urls.size * 4)
        urls.distinct().forEach { url ->
            args.add("-c")
            args.add("http.$url.sslVerify=true")
            args.add("-c")
            args.add("http.$url.followRedirects=false")
        }
        return args
    }

    data class SshEndpoint(val host: String, val port: Int) {
        /** OpenSSH uses a bracketed host key name only for non-default ports. */
        fun knownHostsLookupKey(): String = if (port == 22) host else "[$host]:$port"
    }

    /**
     * Accept only conventional SSH Git URLs with a non-empty username, validated host/port,
     * and a simple repository path. This deliberately excludes passwords, query strings,
     * fragments, percent-encoded paths, IPv6 literals and shell metacharacters.
     */
    fun sshEndpoint(raw: String): SshEndpoint? {
        if (raw.length !in 1..2048 || raw.any { it.isISOControl() || it.isWhitespace() }) return null
        val scp = Regex("^([A-Za-z0-9][A-Za-z0-9._-]{0,63})@([A-Za-z0-9.-]{1,253}):([A-Za-z0-9._/-]{1,1024})$")
            .matchEntire(raw)
        if (scp != null) {
            val host = scp.groupValues[2]
            val path = scp.groupValues[3]
            if (!isSafeSshHost(host) || !isSafeSshRepoPath(path)) return null
            return SshEndpoint(host, 22)
        }
        return try {
            val uri = URI(raw)
            if (!uri.scheme.equals("ssh", true) || uri.rawQuery != null || uri.rawFragment != null ||
                uri.rawUserInfo.isNullOrBlank() || !uri.rawUserInfo.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")) ||
                uri.rawUserInfo.contains(':') || uri.rawPath.isNullOrBlank() || uri.rawPath.contains('%')) return null
            val host = uri.host ?: return null
            val port = if (uri.port == -1) 22 else uri.port
            if (port !in 1..65535 || !isSafeSshHost(host) || !isSafeSshRepoPath(uri.rawPath)) return null
            SshEndpoint(host, port)
        } catch (_: Throwable) {
            null
        }
    }

    private fun isSafeSshHost(host: String): Boolean {
        if (host.isBlank() || host.length > 253 || host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        return host.split('.').all { label ->
            label.length in 1..63 && label.matches(Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?$"))
        }
    }

    private fun isSafeSshRepoPath(raw: String): Boolean {
        if (raw.isBlank() || raw.length > 1024 || raw.startsWith('-')) return false
        if (!raw.matches(Regex("^/?[A-Za-z0-9._/-]+$"))) return false
        if (raw.contains("//")) return false
        val parts = raw.removePrefix("/").split('/')
        return parts.isNotEmpty() && parts.all { it.isNotBlank() && it != "." && it != ".." }
    }

    fun isSafeSshRemoteUrl(raw: String): Boolean = sshEndpoint(raw) != null

    /** All effective URLs must use one guarded transport; mixed HTTPS/SSH remotes are rejected. */
    fun remoteTransportKind(urls: List<String>): String? {
        if (urls.isEmpty() || urls.size > 10) return null
        return when {
            urls.all { isSafeHttpsRemoteUrl(it) } -> "https"
            urls.all { isSafeSshRemoteUrl(it) } -> "ssh"
            else -> null
        }
    }

    fun sshKnownHostsLookupKeys(urls: List<String>): List<String>? {
        if (remoteTransportKind(urls) != "ssh") return null
        val keys = urls.map { sshEndpoint(it)?.knownHostsLookupKey() ?: return null }.distinct()
        return keys.takeIf { it.isNotEmpty() && it.size <= 10 }
    }

    fun isSafeRemoteUrl(raw: String): Boolean = isSafeHttpsRemoteUrl(raw) || isSafeSshRemoteUrl(raw)

    /** Linked-worktree metadata may be beside the selected worktree, but not on another
     * shared-storage volume or in app-private/other app storage. */
    fun isSameSharedStorageVolume(worktreePath: String, metadataPath: String): Boolean {
        fun volumeRoot(path: String): String? {
            val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return null
            if (canonical == "/storage/emulated/0" || canonical.startsWith("/storage/emulated/0/")) {
                return "/storage/emulated/0"
            }
            if (!canonical.startsWith("/storage/")) return null
            val volume = canonical.removePrefix("/storage/").substringBefore('/')
            if (volume.isBlank() || volume == "emulated" || volume == "self") return null
            return "/storage/$volume"
        }
        val workspaceVolume = volumeRoot(worktreePath) ?: return false
        return workspaceVolume == volumeRoot(metadataPath)
    }

    fun repoState(workspace: File): RepoState {
        val ws = try { workspace.canonicalFile } catch (t: Throwable) {
            return RepoState(workspace.absolutePath, false, "", "invalid", "", "", false, "", emptyList(),
                "Workspace path could not be canonicalized: ${t.message}")
        }
        if (!ws.isDirectory) {
            return RepoState(ws.path, false, "", "missing", "", "", false, "", emptyList(), "Workspace directory does not exist.")
        }
        val git = File(ws, ".git")
        if (git.isDirectory && !Files.isSymbolicLink(git.toPath())) {
            val metadata = try { git.canonicalFile } catch (_: Throwable) { git.absoluteFile }
            if (!metadata.isDirectory || !metadata.canRead()) {
                return RepoState(ws.path, false, ws.path, "directory", metadata.path, metadata.path, false, "", emptyList(),
                    "The repository .git directory is not readable.")
            }
            val nested = findNestedRepositories(ws)
            return RepoState(ws.path, true, ws.path, "directory", metadata.path, metadata.path, false, "", nested, "")
        }
        if (git.isFile && !Files.isSymbolicLink(git.toPath())) {
            val linked = resolveLinkedWorktreeMetadata(ws, git)
            if (linked != null) {
                val nested = findNestedRepositories(ws)
                return RepoState(ws.path, true, ws.path, "file", linked.gitDir.path, linked.commonDir.path, true, "", nested, "")
            }
            return RepoState(ws.path, false, ws.path, "file", "", "", true, "", emptyList(),
                "The .git file is not a valid linked-worktree pointer. Its gitdir, backlink and commondir metadata must agree and resolve to a standard Git worktrees directory.")
        }
        if (git.exists() || Files.isSymbolicLink(git.toPath())) {
            return RepoState(ws.path, false, ws.path, "unsupported", "", "", false, "", emptyList(),
                "The selected folder contains an unsupported or symbolic-link .git entry.")
        }
        val ancestor = findAncestorRepository(ws)
        if (ancestor != null) {
            return RepoState(ws.path, false, "", "missing", "", "", false, ancestor.path, emptyList(),
                "The selected folder is inside an existing Git repository at ${ancestor.path}. Select the repository root instead of a subfolder, or initialize a separate repository only after choosing an isolated folder.")
        }
        return RepoState(ws.path, false, "", "missing", "", "", false, "", emptyList(), "")
    }

    /** All linked worktrees share refs/config/object metadata; serialize their CodeSpace writes together. */
    fun writeLockKey(state: RepoState): String = state.commonDir.ifBlank { state.workspacePath }

    private data class LinkedWorktreeMetadata(val gitDir: File, val commonDir: File)

    /**
     * Resolve a standard Git linked-worktree layout without trusting the .git file alone.
     * Git's worktree-specific gitdir must point back to this .git file, and commondir must
     * resolve to the containing repository's .git directory. Arbitrary gitdir redirection
     * is rejected.
     */
    private fun resolveLinkedWorktreeMetadata(worktree: File, gitFile: File): LinkedWorktreeMetadata? {
        return try {
            if (Files.size(gitFile.toPath()) !in 1L..4096L) return null
            val gitText = gitFile.readText(Charsets.UTF_8)
            val gitMatch = Regex("^gitdir: ([^\\r\\n]+)\\n?$", RegexOption.MULTILINE).matchEntire(gitText) ?: return null
            val gitDir = resolveMetadataPath(gitMatch.groupValues[1], worktree) ?: return null
            if (!gitDir.isDirectory || !gitDir.canRead()) return null

            val worktreesDir = gitDir.parentFile?.canonicalFile ?: return null
            if (worktreesDir.name != "worktrees") return null
            val commonDir = worktreesDir.parentFile?.canonicalFile ?: return null
            if (!commonDir.isDirectory || !commonDir.canRead() || !isSafeMetadataDirectory(commonDir)) return null
            val configFile = File(commonDir, "config")
            val objectsDir = File(commonDir, "objects")
            val refsDir = File(commonDir, "refs")
            val commonWorktreesDir = File(commonDir, "worktrees")
            if (!configFile.isFile || Files.isSymbolicLink(configFile.toPath()) ||
                !objectsDir.isDirectory || Files.isSymbolicLink(objectsDir.toPath()) ||
                !refsDir.isDirectory || Files.isSymbolicLink(refsDir.toPath()) ||
                !commonWorktreesDir.isDirectory || Files.isSymbolicLink(commonWorktreesDir.toPath())) return null

            val commondirFile = File(gitDir, "commondir")
            val backLinkFile = File(gitDir, "gitdir")
            val headFile = File(gitDir, "HEAD")
            val commonPointer = readMetadataLine(commondirFile) ?: return null
            val backLink = readMetadataLine(backLinkFile) ?: return null
            if (!headFile.isFile || Files.isSymbolicLink(headFile.toPath())) return null

            val resolvedCommon = resolveMetadataPath(commonPointer, gitDir) ?: return null
            if (resolvedCommon != commonDir) return null
            val expectedBackLink = gitFile.canonicalFile
            val resolvedBackLink = resolveMetadataPath(backLink, gitDir) ?: return null
            if (resolvedBackLink != expectedBackLink) return null

            // A normal linked worktree's private gitdir is exactly one directory below
            // <common-dir>/worktrees; no arbitrary subdirectory or sibling target is accepted.
            if (gitDir.parentFile?.canonicalFile != File(commonDir, "worktrees").canonicalFile ||
                gitDir.name.isBlank() || gitDir.name == "." || gitDir.name == "..") return null
            if (!isSafeMetadataDirectory(gitDir)) return null
            LinkedWorktreeMetadata(gitDir, commonDir)
        } catch (_: Throwable) {
            null
        }
    }

    private fun readMetadataLine(file: File): String? {
        if (!file.isFile || Files.isSymbolicLink(file.toPath()) || Files.size(file.toPath()) !in 1L..4096L) return null
        val text = file.readText(Charsets.UTF_8)
        val line = text.removeSuffix("\n")
        if (line.isBlank() || line.contains('\n') || line.contains('\r') || line.any { it.code < 32 || it.code == 127 }) return null
        return line
    }

    private fun resolveMetadataPath(raw: String, base: File): File? {
        if (raw.isBlank() || raw.length > 2048 || raw.any { it.code < 32 || it.code == 127 }) return null
        val candidate = File(raw).let { if (it.isAbsolute) it else File(base, raw) }
        // Inspect the unresolved path before canonicalization; checking only the canonical
        // target would hide a symlink used by the pointer to redirect metadata.
        if (!hasNoSymlinkPathComponents(candidate)) return null
        val canonical = candidate.canonicalFile
        if (!canonical.exists() || !isSafeMetadataDirectoryPath(canonical)) return null
        return canonical
    }

    private fun isSafeMetadataDirectory(directory: File): Boolean =
        directory.isDirectory && !Files.isSymbolicLink(directory.toPath()) && isSafeMetadataDirectoryPath(directory)

    private fun isSafeMetadataDirectoryPath(directory: File): Boolean = hasNoSymlinkPathComponents(directory)

    /** Checks each path component before resolving `..`, so symlinks cannot disappear during normalization. */
    private fun hasNoSymlinkPathComponents(path: File): Boolean {
        val absolute = path.absoluteFile.toPath()
        var cursor = absolute.root?.toFile() ?: return false
        for (part in absolute) {
            when (val segment = part.toString()) {
                "", "." -> Unit
                ".." -> cursor = cursor.parentFile ?: return false
                else -> {
                    cursor = File(cursor, segment)
                    if (Files.isSymbolicLink(cursor.toPath())) return false
                }
            }
        }
        return true
    }

    private fun findAncestorRepository(workspace: File): File? {
        var parent = workspace.parentFile
        while (parent != null) {
            if (File(parent, ".git").exists()) return parent
            val path = parent.path
            if (path == "/" || path == "/storage" || path == "/storage/emulated/0") break
            parent = parent.parentFile
        }
        return null
    }

    private fun findNestedRepositories(root: File): List<String> {
        val found = mutableListOf<String>()
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && found.size < 20 && visited < 2000) {
            val (dir, depth) = queue.removeFirst()
            if (depth >= 3) continue
            val children = try { dir.listFiles()?.toList().orEmpty() } catch (_: Throwable) { emptyList() }
            for (child in children) {
                visited++
                if (child.name == ".git") {
                    if (depth > 0) found.add(dir.path)
                    continue
                }
                if (child.name in setOf("node_modules", ".gradle", ".codespace-python", "build")) continue
                if (child.isDirectory && !Files.isSymbolicLink(child.toPath())) queue.add(child to depth + 1)
            }
        }
        return found.distinct().take(20)
    }
}
