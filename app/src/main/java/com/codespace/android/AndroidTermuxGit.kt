package com.codespace.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

/**
 * Dedicated SAF-aware Termux Git bridge.
 *
 * - Reuses the existing Termux RUN_COMMAND implementation in AndroidOpenCodeRuntime.
 * - Executes the real Termux Git binary against the verified live SAF filesystem path.
 * - Never uses the app-private SAF execution mirror as a Git repository.
 * - Passes CodeSpace executables and arguments separately; the only Git SSH command is a fixed
 *   constant, with no workspace or remote URL interpolated into that shell command.
 * - Applies the pure allowlist/path policy in TermuxGitPolicy before execution.
 * - Read operations do not prompt; every write operation is approved by MainActivity.
 */
internal object AndroidTermuxGit {
    const val TERMUX_GIT_PATH = "/data/data/com.termux/files/usr/bin/git"
    private const val TERMUX_ENV_PATH = "/data/data/com.termux/files/usr/bin/env"
    private const val TERMUX_SSH_PATH = "/data/data/com.termux/files/usr/bin/ssh"
    private const val TERMUX_SSH_KEYGEN_PATH = "/data/data/com.termux/files/usr/bin/ssh-keygen"
    private const val TERMUX_KNOWN_HOSTS_PATH = "/data/data/com.termux/files/home/.ssh/known_hosts"
    private const val TERMUX_SSH_COMMAND = "/data/data/com.termux/files/usr/bin/ssh -F /dev/null -o BatchMode=yes -o PubkeyAuthentication=yes -o PreferredAuthentications=publickey -o PasswordAuthentication=no -o KbdInteractiveAuthentication=no -o StrictHostKeyChecking=yes -o UserKnownHostsFile=/data/data/com.termux/files/home/.ssh/known_hosts -o GlobalKnownHostsFile=/dev/null -o UpdateHostKeys=no -o VerifyHostKeyDNS=no -o CanonicalizeHostname=no -o ProxyCommand=none -o ProxyJump=none -o PermitLocalCommand=no -o ForwardAgent=no -o RequestTTY=no -o ClearAllForwardings=yes -o ControlMaster=no -o ControlPath=none -o ConnectTimeout=10"
    private const val DEFAULT_TIMEOUT_MS = 30_000
    private const val MAX_TIMEOUT_MS = 120_000
    private const val MAX_OUTPUT_CHARS = 200_000
    private const val PROBE_TIMEOUT_MS = 15_000

    private val active = ConcurrentHashMap<String, ActiveOp>()
    private val writeLocks = ConcurrentHashMap<String, ReentrantLock>()

    private data class ActiveOp(val workspace: String, val startedAt: Long, val cancel: AtomicBoolean)

    data class Workspace(val treeUri: String, val posixPath: String, val identity: String)

    enum class Kind { READ, WRITE }

    /**
     * Resolve the selected SAF tree to the live shared-storage path Termux can access.
     * The execution mirror and any content://-only provider are deliberately rejected.
     */
    fun resolveSafWorkspace(context: Context, prefs: android.content.SharedPreferences): Result<Workspace> {
        val treeUri = prefs.getString("workspace_tree_uri", "")?.trim().orEmpty()
        if (treeUri.isBlank()) return Result.failure(IllegalStateException("No SAF workspace is selected."))
        val uri = try { android.net.Uri.parse(treeUri) } catch (_: Throwable) {
            return Result.failure(IllegalArgumentException("The selected SAF workspace URI is invalid. Select the folder again."))
        }
        val permissionOk = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        if (!permissionOk) {
            return Result.failure(SecurityException("The selected folder's permission was revoked or is not read/write. Open Folder and select it again."))
        }
        val resolved = AndroidOpenCodeWorkspace.resolve(context, treeUri, null)
        val path = resolved.posixPath ?: return Result.failure(IllegalStateException(
            when (resolved.reason) {
                "saf-mirror" -> "This SAF folder does not expose a live filesystem path that Termux Git can use. CodeSpace will not use the app-private execution mirror for Git. Choose a storage-backed folder (for example Internal storage/Website) or use the app-private Local workspace."
                else -> "The selected SAF workspace could not be resolved to a live filesystem path (${resolved.reason})."
            }
        ))
        if (resolved.mirror) {
            return Result.failure(IllegalStateException("The SAF execution mirror is not a Git repository and is never used by the Termux Git bridge."))
        }
        val file = try { File(path).canonicalFile } catch (t: Throwable) {
            return Result.failure(IllegalStateException("The selected workspace path could not be validated: ${t.message}"))
        }
        if (!file.isDirectory) return Result.failure(IllegalStateException("The selected workspace path is not an existing directory: ${file.path}"))
        if (!file.canRead()) return Result.failure(IllegalStateException("The selected workspace path is not readable: ${file.path}"))
        val storagePath = file.path
        val sharedStorage = storagePath == "/storage/emulated/0" ||
            storagePath.startsWith("/storage/emulated/0/") ||
            storagePath.startsWith("/storage/")
        if (!sharedStorage) {
            return Result.failure(SecurityException("Resolved SAF path is outside supported shared storage: $storagePath"))
        }
        return Result.success(Workspace(treeUri, file.path, identityFor(treeUri)))
    }

    private fun identityFor(treeUri: String): String = MessageDigest.getInstance("SHA-256")
        .digest(treeUri.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .take(16)

    /**
     * Verify that every effective SSH remote has a user-pinned host key in Termux's known_hosts.
     * This is a preflight only; OpenSSH repeats strict host-key verification during transport.
     * New keys are never accepted or written automatically.
     */
    fun verifySshHostKeys(context: Context, urls: List<String>): JSONObject {
        val lookupKeys = TermuxGitPolicy.sshKnownHostsLookupKeys(urls)
            ?: return errorJson("The approved remote URLs are not a consistent, valid SSH transport.", "INVALID_SSH_REMOTE")
        if (!AndroidOpenCodeRuntime.termuxInstalled(context)) {
            return errorJson("Termux is not installed; the SAF SSH Git bridge requires Termux OpenSSH.", "TERMUX_NOT_INSTALLED")
        }
        if (!AndroidOpenCodeRuntime.termuxPermissionGranted(context)) {
            return errorJson("Termux RUN_COMMAND permission is not granted.", "PERMISSION_NOT_GRANTED")
        }
        val sshProbe = try {
            AndroidOpenCodeRuntime.runTermuxCommand(context.applicationContext, TERMUX_SSH_PATH,
                arrayOf("-V"), AndroidOpenCodeRuntime.TERMUX_HOME, 10_000)
        } catch (t: Throwable) {
            return errorJson("Termux OpenSSH could not be started: ${t.message}", "SSH_UNAVAILABLE")
        }
        if (sshProbe.state != AndroidOpenCodeRuntime.TermuxState.OK || sshProbe.exitCode != 0) {
            return errorJson("Termux OpenSSH is unavailable. Install or repair the Termux openssh package before retrying.", "SSH_UNAVAILABLE")
        }
        for (key in lookupKeys) {
            val check = try {
                AndroidOpenCodeRuntime.runTermuxCommand(context.applicationContext, TERMUX_SSH_KEYGEN_PATH,
                    arrayOf("-F", key, "-f", TERMUX_KNOWN_HOSTS_PATH), AndroidOpenCodeRuntime.TERMUX_HOME, 10_000)
            } catch (t: Throwable) {
                return errorJson("Could not inspect Termux known_hosts for $key: ${t.message}", "SSH_KNOWN_HOSTS_UNAVAILABLE")
            }
            if (check.state != AndroidOpenCodeRuntime.TermuxState.OK || check.exitCode != 0 || check.stdout.isBlank()) {
                return errorJson(
                    "No pinned SSH host key was found for $key in Termux ~/.ssh/known_hosts. Add the server key in Termux only after independently verifying its fingerprint with the Git host/provider; CodeSpace will not auto-accept unknown keys.",
                    "SSH_HOST_KEY_NOT_PINNED"
                )
            }
        }
        return JSONObject().put("ok", true).put("verifiedHosts", JSONArray(lookupKeys))
    }

    fun repoState(workspacePath: String): JSONObject = repoStateJson(TermuxGitPolicy.repoState(File(workspacePath)))

    private fun repoStateJson(state: TermuxGitPolicy.RepoState): JSONObject {
        val nested = JSONArray()
        state.nestedRepositories.forEach { nested.put(it) }
        return JSONObject()
            .put("workspacePath", state.workspacePath)
            .put("isRepo", state.isRepo)
            .put("root", state.root)
            .put("gitEntry", state.gitEntry)
            .put("gitDir", state.gitDir)
            .put("commonDir", state.commonDir)
            .put("isLinkedWorktree", state.isLinkedWorktree)
            .put("ambiguousAncestor", state.ambiguousAncestor)
            .put("nestedRepositories", nested)
            .put("error", state.error)
    }

    /** Real executable + workspace probe used by runtime capability reporting. */
    fun availability(context: Context, prefs: android.content.SharedPreferences): JSONObject {
        val workspace = resolveSafWorkspace(context, prefs)
        val base = JSONObject().put("gitPath", TERMUX_GIT_PATH)
        if (workspace.isFailure) {
            val error = workspace.exceptionOrNull()?.message ?: "SAF workspace unavailable"
            return base.put("available", false).put("code", "WORKSPACE_UNAVAILABLE")
                .put("termuxInstalled", AndroidOpenCodeRuntime.termuxInstalled(context))
                .put("termuxPermissionGranted", AndroidOpenCodeRuntime.termuxPermissionGranted(context))
                .put("reason", error)
        }
        val ws = workspace.getOrThrow()
        val installed = AndroidOpenCodeRuntime.termuxInstalled(context)
        val permission = AndroidOpenCodeRuntime.termuxPermissionGranted(context)
        base.put("termuxInstalled", installed)
            .put("termuxPermissionGranted", permission)
            .put("workspaceResolved", true)
            .put("workspacePath", ws.posixPath)
            .put("workspaceWritableByApp", File(ws.posixPath).canWrite())
        val repo = TermuxGitPolicy.repoState(File(ws.posixPath))
        base.put("repo", repoStateJson(repo))
        if (!installed) return base.put("available", false).put("code", "TERMUX_NOT_INSTALLED").put("reason", "Termux is not installed.")
        if (!permission) return base.put("available", false).put("code", "PERMISSION_NOT_GRANTED").put("reason", "Termux RUN_COMMAND permission is not granted.")
        val probe = probeExecutable(context, ws.posixPath)
        base.put("probe", probe)
        val available = probe.optBoolean("ok", false)
        base.put("available", available)
        if (available) {
            base.put("version", probe.optString("stdout", "").trim().lineSequence().firstOrNull().orEmpty())
        } else {
            base.put("code", "EXECUTABLE_UNAVAILABLE")
            base.put("reason", probe.optString("error", "Termux Git did not respond."))
        }
        return base
    }

    private fun probeExecutable(context: Context, workspacePath: String): JSONObject {
        return try {
            val result = AndroidOpenCodeRuntime.runTermuxCommand(
                context.applicationContext,
                TERMUX_GIT_PATH,
                arrayOf("-C", workspacePath, "--version"),
                AndroidOpenCodeRuntime.TERMUX_HOME,
                PROBE_TIMEOUT_MS
            )
            val ok = result.state == AndroidOpenCodeRuntime.TermuxState.OK && result.exitCode == 0
            JSONObject()
                .put("ok", ok)
                .put("exitCode", result.exitCode)
                .put("state", result.state.name)
                .put("stdout", result.stdout.take(2000))
                .put("stderr", result.stderr.take(4000))
                .put("error", if (ok) "" else bestError(result, result.stdout, result.stderr))
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", "Termux Git probe failed: ${t.message}")
        }
    }

    /**
     * Validate the active SAF workspace and run one audited Git command.
     * commitIdentity is only supplied internally by the approved commit route.
     */
    fun runForSelectedWorkspace(
        context: Context,
        prefs: android.content.SharedPreferences,
        args: List<String>,
        kind: Kind,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        commitIdentity: Pair<String, String>? = null,
        remoteTransport: Boolean = false,
        remoteTransportUrls: List<String> = emptyList()
    ): JSONObject {
        val workspace = resolveSafWorkspace(context, prefs).getOrElse {
            return errorJson(it.message ?: "SAF workspace unavailable", if (it is SecurityException) "WORKSPACE_DENIED" else "WORKSPACE_UNAVAILABLE")
        }
        return runAt(context, workspace, args, kind, timeoutMs, commitIdentity, remoteTransport, remoteTransportUrls)
    }

    /**
     * Run a group of SAF Git steps while holding one common-repository write lock. Linked
     * worktrees share refs/config metadata, so the common dir serializes writes across all of them.
     * The callback runs on the lock-owning thread; nested WRITE calls are safe because it is
     * reentrant. Re-resolve the selected tree after acquiring the lock to reject workspace swaps.
     */
    fun <T> withSelectedWorkspaceWriteLock(
        context: Context,
        prefs: android.content.SharedPreferences,
        action: (Workspace) -> T
    ): T {
        val initial = resolveSafWorkspace(context, prefs).getOrThrow()
        val canonical = File(initial.posixPath).canonicalFile
        val initialRepo = TermuxGitPolicy.repoState(canonical)
        val lockKey = TermuxGitPolicy.writeLockKey(initialRepo)
        val lock = writeLocks.computeIfAbsent(lockKey) { ReentrantLock() }
        check(lock.tryLock()) { "Another Git write operation is already running for this repository." }
        try {
            val current = resolveSafWorkspace(context, prefs).getOrThrow()
            check(current.identity == initial.identity && current.posixPath == canonical.path) {
                "The selected SAF workspace changed while the Git operation was being prepared. Retry the operation."
            }
            val currentRepo = TermuxGitPolicy.repoState(canonical)
            check(currentRepo.commonDir == initialRepo.commonDir && currentRepo.gitDir == initialRepo.gitDir) {
                "The repository metadata changed while the Git operation was being prepared. Retry the operation."
            }
            return action(initial.copy(posixPath = canonical.path))
        } finally {
            lock.unlock()
        }
    }

    fun runForWorkspace(
        context: Context,
        workspace: Workspace,
        args: List<String>,
        kind: Kind,
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        remoteTransport: Boolean = false,
        remoteTransportUrls: List<String> = emptyList()
    ): JSONObject = runAt(context, workspace, args, kind, timeoutMs, null, remoteTransport, remoteTransportUrls)

    private fun runAt(
        context: Context,
        workspace: Workspace,
        args: List<String>,
        kind: Kind,
        timeoutMs: Int,
        commitIdentity: Pair<String, String>?,
        remoteTransport: Boolean,
        remoteTransportUrls: List<String>
    ): JSONObject {
        if (!AndroidOpenCodeRuntime.termuxInstalled(context)) {
            return errorJson("Termux is not installed.", "TERMUX_NOT_INSTALLED")
        }
        if (!AndroidOpenCodeRuntime.termuxPermissionGranted(context)) {
            return errorJson("Termux RUN_COMMAND permission is not granted.", "PERMISSION_NOT_GRANTED")
        }
        val policyKind = if (kind == Kind.READ) TermuxGitPolicy.Kind.READ else TermuxGitPolicy.Kind.WRITE
        val validated = TermuxGitPolicy.validateArgs(args, policyKind)
            ?: return errorJson("Unsupported or unsafe Git arguments.", "INVALID_ARGUMENTS")
        val file = try { File(workspace.posixPath).canonicalFile } catch (t: Throwable) {
            return errorJson("Workspace path could not be validated: ${t.message}", "INVALID_WORKSPACE")
        }
        if (!file.isDirectory) return errorJson("Workspace path is not a directory: ${file.path}", "INVALID_WORKSPACE")
        val repo = TermuxGitPolicy.repoState(file)
        val command = validated[0]
        val transportKind = if (remoteTransport) TermuxGitPolicy.remoteTransportKind(remoteTransportUrls) else null
        if (command in setOf("fetch", "push") && transportKind == null) {
            return errorJson("Remote fetch and push require approved effective URLs using one guarded HTTPS or SSH transport.", "UNGUARDED_REMOTE_TRANSPORT")
        }
        if (remoteTransport && remoteTransportUrls.isNotEmpty() && transportKind == null) {
            return errorJson("Remote transport URLs are mixed or do not match the HTTPS/SSH allowlist.", "INVALID_REMOTE_TRANSPORT_URL")
        }
        val networkTransport = remoteTransport && transportKind != null
        val urlSecurityArgs = if (transportKind == "https") TermuxGitPolicy.remoteUrlSecurityConfig(remoteTransportUrls)
            ?: return errorJson("Remote HTTPS security settings could not be constructed safely.", "INVALID_REMOTE_TRANSPORT_URL")
            else emptyList()
        if (repo.isLinkedWorktree) {
            if (!repo.isRepo || repo.gitDir.isBlank() || repo.commonDir.isBlank() || repo.error.isNotBlank()) {
                return errorJson(repo.error.ifBlank { "The linked worktree metadata is incomplete or invalid." }, "INVALID_LINKED_WORKTREE")
            }
            if (!TermuxGitPolicy.isSameSharedStorageVolume(file.path, repo.gitDir) ||
                !TermuxGitPolicy.isSameSharedStorageVolume(file.path, repo.commonDir)) {
                return errorJson("Linked worktree metadata must remain on the same shared-storage volume as the selected worktree.", "WORKTREE_METADATA_OUTSIDE_VOLUME")
            }
        }
        if (repo.ambiguousAncestor.isNotBlank()) return errorJson(repo.error, "AMBIGUOUS_REPOSITORY")
        if (repo.error.isNotBlank() && repo.gitEntry in setOf("unsupported", "file", "directory")) {
            return errorJson(repo.error, "INVALID_REPOSITORY")
        }
        if (command == "init") {
            if (repo.isRepo) return errorJson("This folder is already a Git repository. Existing repositories are never overwritten.", "ALREADY_REPOSITORY")
            if (!file.canWrite()) return errorJson("The selected folder is not writable: ${file.path}", "WORKSPACE_NOT_WRITABLE")
        } else {
            if (!repo.isRepo) return errorJson("This folder is not a Git repository. Use the explicit approved repository initialization action first.", "NOT_A_REPOSITORY")
            if (kind == Kind.WRITE) {
                if (!file.canWrite()) return errorJson("The selected folder is not writable: ${file.path}", "WORKSPACE_NOT_WRITABLE")
                val metadataDirs = listOf(repo.gitDir, repo.commonDir).filter { it.isNotBlank() }.distinct().map { File(it) }
                val unwritable = metadataDirs.firstOrNull { !it.isDirectory || !it.canWrite() }
                if (unwritable != null) {
                    return errorJson("Termux Git cannot write repository metadata in ${unwritable.path}. Check Android shared-storage access for Termux.", "GIT_METADATA_NOT_WRITABLE")
                }
            }
        }

        val writeLock = if (kind == Kind.WRITE) {
            val repositoryLockKey = TermuxGitPolicy.writeLockKey(repo)
            writeLocks.computeIfAbsent(repositoryLockKey) { ReentrantLock() }
        } else null
        if (writeLock != null && !writeLock.tryLock()) {
            return errorJson("Another Termux Git write operation is already running for this workspace.", "BUSY")
        }
        val operationId = "git_" + System.currentTimeMillis().toString(36) + "_" + (Math.random() * 1e9).toLong().toString(36)
        val cancel = AtomicBoolean(false)
        active[operationId] = ActiveOp(file.path, System.currentTimeMillis(), cancel)
        val started = System.currentTimeMillis()
        try {
            val commandArgs = ArrayList<String>(validated.size + 32)
            if (remoteTransport) {
                // Both transports disable repository hooks/fsmonitor, credential prompts,
                // submodule recursion and push signing. Protocol and authentication settings
                // are then pinned for the approved HTTPS or SSH transport only.
                commandArgs.addAll(listOf(
                    "-c", "core.hooksPath=/dev/null",
                    "-c", "core.fsmonitor=false",
                    "-c", "credential.helper=",
                    "-c", "credential.interactive=false",
                    "-c", "push.recurseSubmodules=no",
                    "-c", "push.gpgSign=false",
                    "-c", "protocol.allow=never"
                ))
                if (transportKind == "https") {
                    commandArgs.addAll(listOf(
                        "-c", "credential.helper=store",
                        "-c", "http.sslVerify=true",
                        "-c", "http.followRedirects=false",
                        "-c", "protocol.https.allow=always"
                    ))
                    // Git URL-scoped http.* settings can override generic -c values.
                    commandArgs.addAll(urlSecurityArgs)
                } else if (transportKind == "ssh") {
                    val remote = validated.getOrNull(3)
                        ?: return errorJson("SSH remote name is missing from the validated Git command.", "INVALID_SSH_REMOTE")
                    // Fixed command only: no user input is interpolated into a shell command.
                    // OpenSSH ignores user ssh_config and requires a pre-pinned known_hosts key.
                    commandArgs.addAll(listOf(
                        "-c", "core.sshCommand=$TERMUX_SSH_COMMAND",
                        "-c", "protocol.ssh.allow=always",
                        "-c", "protocol.https.allow=never",
                        "-c", "remote.$remote.uploadpack=git-upload-pack",
                        "-c", "remote.$remote.receivepack=git-receive-pack"
                    ))
                }
            }
            commandArgs.add("-C")
            commandArgs.add(file.path)
            if (commitIdentity != null) {
                commandArgs.add("-c")
                commandArgs.add("user.name=${commitIdentity.first}")
                commandArgs.add("-c")
                commandArgs.add("user.email=${commitIdentity.second}")
            }
            commandArgs.addAll(validated)
            // Termux RUN_COMMAND inherits Termux's process environment. For network Git
            // operations, invoke through the fixed Termux env binary to remove Git's SSH and
            // config injection variables, disable system config/prompts, and whitelist exactly
            // one protocol. Other (non-transport) Git operations keep the direct executable path.
            val executable = if (networkTransport) TERMUX_ENV_PATH else TERMUX_GIT_PATH
            val executionArgs = if (networkTransport) buildList {
                listOf("GIT_SSH_COMMAND", "GIT_SSH", "GIT_EXEC_PATH", "GIT_CONFIG_PARAMETERS", "GIT_CONFIG_COUNT",
                    "GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_OBJECT_DIRECTORY",
                    "GIT_ALTERNATE_OBJECT_DIRECTORIES", "GIT_COMMON_DIR", "GIT_PREFIX",
                    "GIT_PROXY_COMMAND", "GIT_ASKPASS", "SSH_ASKPASS").forEach {
                    add("-u"); add(it)
                }
                add("GIT_CONFIG_NOSYSTEM=1")
                add("GIT_TERMINAL_PROMPT=0")
                add("GIT_ALLOW_PROTOCOL=$transportKind")
                add("GIT_SSH_VARIANT=ssh")
                add(TERMUX_GIT_PATH)
                addAll(commandArgs)
            }.toTypedArray() else commandArgs.toTypedArray()
            val result = AndroidOpenCodeRuntime.runTermuxCommand(
                context.applicationContext,
                executable,
                executionArgs,
                AndroidOpenCodeRuntime.TERMUX_HOME,
                timeoutMs.coerceIn(5_000, MAX_TIMEOUT_MS),
                cancel
            )
            val ok = result.state == AndroidOpenCodeRuntime.TermuxState.OK && result.exitCode == 0
            val stdout = result.stdout.take(MAX_OUTPUT_CHARS)
            val stderr = result.stderr.take(MAX_OUTPUT_CHARS)
            return JSONObject()
                .put("ok", ok)
                .put("exitCode", result.exitCode)
                .put("stdout", stdout)
                .put("stderr", stderr)
                .put("state", result.state.name)
                .put("elapsedMs", System.currentTimeMillis() - started)
                .put("workspacePath", file.path)
                .put("operationId", operationId)
                .put("operation", command)
                .put("kind", kind.name.lowercase())
                .put("runtime", "termux_git")
                .put("timeoutMs", timeoutMs.coerceIn(5_000, MAX_TIMEOUT_MS))
                .put("timedOut", result.state == AndroidOpenCodeRuntime.TermuxState.EXTERNAL_COMMANDS_DISABLED_OR_NO_RESPONSE)
                .put("cancelled", result.state == AndroidOpenCodeRuntime.TermuxState.CANCELLED)
                .put("error", if (ok) "" else bestError(result, stdout, stderr))
        } catch (t: Throwable) {
            return errorJson("Termux Git execution failed: ${t.message}", "EXECUTION_FAILED")
        } finally {
            active.remove(operationId)
            if (writeLock != null) writeLock.unlock()
        }
    }

    fun cancel(operationId: String): JSONObject {
        val op = active[operationId]
            ?: return JSONObject().put("ok", false).put("supported", true).put("error", "No active Termux Git operation with that id.")
        op.cancel.set(true)
        return JSONObject().put("ok", true).put("supported", true).put("operationId", operationId)
            .put("note", "The CodeSpace wait was cancelled. Termux RUN_COMMAND exposes no public process handle, so an already-running Git process may finish; the caller will receive a CANCELLED result and never a false success.")
    }

    fun cancelAll(): JSONObject {
        val ids = JSONArray()
        active.keys.toList().sorted().forEach { id ->
            active[id]?.cancel?.set(true)
            ids.put(id)
        }
        return JSONObject().put("ok", true).put("supported", true).put("operationIds", ids)
            .put("note", "Cancellation stops the CodeSpace wait. Termux RUN_COMMAND exposes no public process handle, so an already-running Git process may finish; results are reported as CANCELLED, never as success.")
    }

    fun activeOperations(): JSONObject {
        val rows = JSONArray()
        active.entries.sortedBy { it.key }.forEach { (id, op) ->
            rows.put(JSONObject().put("id", id).put("workspacePath", op.workspace).put("startedAt", op.startedAt))
        }
        return JSONObject().put("active", rows)
    }

    private fun errorJson(message: String, code: String): JSONObject = JSONObject()
        .put("ok", false)
        .put("error", message)
        .put("code", code)
        .put("runtime", "termux_git")

    private fun bestError(result: AndroidOpenCodeRuntime.CommandResult, stdout: String, stderr: String): String {
        val detail = listOf(
            stderr.trim(),
            stdout.trim(),
            AndroidOpenCodeRuntime.stateMessage(result.state)
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        return detail.take(4000).ifBlank { "Termux Git command failed." }
    }
}
