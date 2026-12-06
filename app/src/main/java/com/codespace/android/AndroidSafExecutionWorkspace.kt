package com.codespace.android

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * App-private execution mirror for a SAF tree.
 *
 * SAF providers expose content:// documents, not POSIX cwd paths. Processes therefore run in
 * this app-private mirror. Sync is deliberately conservative: imports never overwrite local
 * edits; exports never overwrite SAF edits made since the last successful import/export.
 * Deletions are not propagated automatically. Symlinks and unsafe relative paths are rejected.
 */
internal object AndroidSafExecutionWorkspace {
    private const val PREF_ROOT = "saf_execution_root"
    private const val MANIFEST = ".codespace-saf-execution.json"
    private const val MAX_FILES = 20000
    private const val MAX_FILE_BYTES = 64L * 1024L * 1024L
    private const val MAX_TOTAL_BYTES = 1024L * 1024L * 1024L
    private const val MAX_TREE_DEPTH = 64
    private const val MAX_TREE_ENTRIES = 100_000
    private const val MAX_MANIFEST_BYTES = 16L * 1024L * 1024L
    private val EXCLUDED_MIRROR_DIRECTORIES = setOf(".git", "node_modules", ".gradle", ".codespace-python")
    private val lock = ReentrantLock()

    fun identityFor(treeUri: String): String = MessageDigest.getInstance("SHA-256")
        .digest(treeUri.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(16)

    fun root(context: Context, identity: String): File {
        val safeId = identity.takeIf { it.matches(Regex("^[a-f0-9]{16}$")) } ?: "default"
        val filesRoot = context.filesDir.canonicalFile
        val base = File(filesRoot, "saf-execution")
        require(!base.isSymbolicLink()) { "SAF execution storage root cannot be a symbolic link" }
        if (!base.exists() && !base.mkdirs()) error("Cannot create SAF execution storage root")
        val identityRoot = File(base, safeId)
        require(!identityRoot.isSymbolicLink()) { "SAF execution identity directory cannot be a symbolic link" }
        if (!identityRoot.exists() && !identityRoot.mkdirs()) error("Cannot create SAF execution identity directory")
        val workspace = File(identityRoot, "workspace")
        require(!workspace.isSymbolicLink()) { "SAF execution workspace root cannot be a symbolic link" }
        if (!workspace.exists() && !workspace.mkdirs()) error("Cannot create SAF execution workspace")
        val canonical = workspace.canonicalFile
        require(canonical.path.startsWith(filesRoot.path + File.separator)) {
            "SAF execution workspace escapes app-private storage"
        }
        return canonical
    }

    fun syncIn(context: Context, treeUri: String, identity: String): JSONObject = lock.withLock {
        try {
            val tree = requireTree(context, treeUri)
            val root = root(context, identity)
            if (!root.exists() && !root.mkdirs()) error("Cannot create SAF execution mirror")
            val manifestFile = File(root.parentFile, MANIFEST)
            val baseline = readManifest(manifestFile)
            // Use DocumentsContract cursors rather than DocumentFile.listFiles(). The latter
            // eagerly materializes every child in a provider directory before our entry cap
            // can run, so a single huge directory could exhaust memory.
            val found = linkedMapOf<String, WorkspaceSearchNode>()
            val seenPaths = HashSet<String>()
            val errors = JSONArray()
            var enumeratedEntries = 0
            fun walk(dir: WorkspaceSearchNode, prefix: String, depth: Int) {
                require(depth <= MAX_TREE_DEPTH) { "SAF workspace exceeds the $MAX_TREE_DEPTH directory-depth limit" }
                dir.visitChildren { child ->
                    enumeratedEntries++
                    require(enumeratedEntries <= MAX_TREE_ENTRIES) { "SAF workspace exceeds the $MAX_TREE_ENTRIES entry limit" }
                    val name = child.name
                    if (name.isBlank()) {
                        errors.put("$prefix: SAF entry has no name")
                        true
                    } else {
                        val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                        requireSafe(rel)
                        if (name in EXCLUDED_MIRROR_DIRECTORIES || name.endsWith(".tmp")) return@visitChildren true
                        require(seenPaths.add(rel)) { "SAF provider returned duplicate document names for: $rel" }
                        when {
                            child.isDirectory -> walk(child, rel, depth + 1)
                            child.isFile -> {
                                if (found.size >= MAX_FILES) error("SAF workspace exceeds $MAX_FILES files")
                                found[rel] = child
                            }
                            else -> error("SAF provider returned an entry without a usable file/directory MIME type: $rel")
                        }
                        true
                    }
                }
            }
            walk(SafWorkspaceSearchNode.fromDocument(context.contentResolver, tree.uri, tree), "", 0)
            if (errors.length() > 0) error("SAF enumeration incomplete; refusing to start execution: $errors")

            val next = baseline.toMutableMap()
            val conflicts = JSONArray()
            var copied = 0
            var actualIncomingBytes = 0L
            for ((rel, doc) in found) {
                val bytes = doc.openInputStream()?.use { readBounded(it, MAX_FILE_BYTES, "SAF file $rel") }
                    ?: error("Cannot read SAF file: $rel")
                actualIncomingBytes += bytes.size
                require(actualIncomingBytes <= MAX_TOTAL_BYTES) { "SAF workspace actual content exceeds the 1 GB execution mirror limit" }
                val incomingHash = sha(bytes)
                val local = safeLocal(root, rel)
                val oldHash = baseline[rel]
                val localHash = if (local.isFile) hashLocalBounded(local, rel) else null
                if (local.exists() && !local.isFile) {
                    conflicts.put(conflict(rel, "execution mirror path is not a regular file")); continue
                }
                if (local.isFile && oldHash == null && localHash != incomingHash) {
                    conflicts.put(conflict(rel, "untracked local mirror content; preserved")); continue
                }
                if (local.isFile && oldHash != null && localHash != oldHash) {
                    if (incomingHash == oldHash) {
                        // Local execution changed the mirror while SAF stayed at the baseline.
                        // Preserve it and let syncOut perform the compare-before-write.
                        continue
                    }
                    if (localHash == incomingHash) {
                        next[rel] = incomingHash
                        continue
                    }
                    conflicts.put(conflict(rel, "local project changes conflict with the SAF version; local copy preserved")); continue
                }
                if (!local.isFile || localHash != incomingHash) {
                    local.parentFile?.let { if (!it.exists() && !it.mkdirs()) error("Cannot create mirror directory for $rel") }
                    atomicLocalWrite(local, bytes)
                    copied++
                }
                next[rel] = incomingHash
            }
            // Respect SAF deletions without losing local work: delete only an unchanged mirror copy.
            for ((rel, oldHash) in baseline) {
                if (isExcludedMirrorPath(rel)) continue
                if (!found.containsKey(rel)) {
                    val local = safeLocal(root, rel)
                    if (local.exists() && !local.isFile) {
                        conflicts.put(conflict(rel, "SAF entry was deleted while the mirror path is not a regular file; local path preserved"))
                    } else if (local.isFile) {
                        val localHash = hashLocalBounded(local, rel)
                        if (localHash == oldHash) {
                            if (local.delete() || !local.exists()) next.remove(rel)
                            else conflicts.put(conflict(rel, "SAF entry was deleted but the unchanged mirror file could not be removed"))
                        } else {
                            conflicts.put(conflict(rel, "deleted in SAF while mirror contains local edits; local copy preserved"))
                        }
                    } else next.remove(rel)
                }
            }
            writeManifest(manifestFile, next)
            val saved = context.getSharedPreferences("codespace", Context.MODE_PRIVATE).edit()
                .putString(PREF_ROOT, root.absolutePath).commit()
            require(saved) { "Could not persist SAF execution mirror location for runtime services" }
            JSONObject().put("ok", conflicts.length() == 0).put("root", root.absolutePath)
                .put("copied", copied).put("files", found.size).put("conflicts", conflicts)
                .put("errors", JSONArray())
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", (t.message ?: "SAF execution sync-in failed").take(1200))
        }
    }

    fun syncOut(context: Context, treeUri: String, identity: String): JSONObject = lock.withLock {
        try {
            val tree = requireTree(context, treeUri)
            val root = root(context, identity)
            require(root.isDirectory) { "SAF execution mirror is missing" }
            val manifestFile = File(root.parentFile, MANIFEST)
            val baseline = readManifest(manifestFile)
            val next = baseline.toMutableMap()
            val conflicts = JSONArray()
            val errors = JSONArray()
            var written = 0
            var reconciled = 0
            val localFiles = enumerateLocalFiles(root)
            var total = 0L
            for (local in localFiles) {
                val rel = root.toPath().relativize(local.toPath()).toString().replace(File.separatorChar, '/')
                requireSafe(rel)
                val bytes = local.inputStream().use { readBounded(it, MAX_FILE_BYTES, "execution output $rel") }
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) error("Execution output exceeds the 1 GB SAF sync limit")
                val newHash = sha(bytes)
                // A persistent MCP process can write while an export snapshot is being read.
                // Refuse a torn snapshot; a later sync can safely retry with the stable file.
                val afterReadHash = hashLocalBounded(local, rel)
                require(afterReadHash == newHash) {
                    "Execution output changed during SAF synchronization: $rel. Retry after the writer is idle."
                }
                val oldHash = baseline[rel]
                if (oldHash == newHash) continue
                val existing = resolve(context, tree.uri, rel)
                val existingHash = if (existing != null && existing.isFile) {
                    context.contentResolver.openInputStream(existing.uri)?.use {
                        sha(readBounded(it, MAX_FILE_BYTES, "SAF file $rel"))
                    } ?: error("Cannot verify existing SAF file: $rel")
                } else null
                when (SafExportPolicy.decide(
                    baselineHash = oldHash,
                    safExists = existing != null,
                    safIsFile = existing?.isFile == true,
                    safHash = existingHash,
                    localHash = newHash
                )) {
                    SafExportDecision.ALREADY_APPLIED -> {
                        // The provider write completed before a previous process interruption,
                        // but its manifest update did not. Reconcile without writing again.
                        next[rel] = newHash
                        reconciled++
                    }
                    SafExportDecision.WRITE_NEW -> {
                        val created = createFile(context, tree.uri, rel)
                        try {
                            writeAndVerify(context, created, rel, bytes, sha(ByteArray(0)))
                        } catch (failure: Throwable) {
                            runCatching { DocumentsContract.deleteDocument(context.contentResolver, created) }
                            throw failure
                        }
                        next[rel] = newHash
                        written++
                    }
                    SafExportDecision.WRITE_EXISTING -> {
                        val target = existing ?: error("SAF export target disappeared: $rel")
                        writeAndVerify(context, target.uri, rel, bytes, oldHash ?: error("Missing SAF export baseline: $rel"))
                        next[rel] = newHash
                        written++
                    }
                    SafExportDecision.CONFLICT -> {
                        conflicts.put(conflict(rel, "SAF file changed or collides with this execution output; newer SAF content preserved"))
                    }
                }
            }
            // A removed local file is never interpreted as a request to delete the user's SAF file.
            writeManifest(manifestFile, next)
            JSONObject().put("ok", conflicts.length() == 0 && errors.length() == 0)
                .put("written", written).put("reconciled", reconciled).put("conflicts", conflicts).put("errors", errors)
                .put("root", root.absolutePath)
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", (t.message ?: "SAF execution sync-out failed").take(1200))
        }
    }

    private fun requireTree(context: Context, raw: String): DocumentFile {
        val uri = Uri.parse(raw)
        require(context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }) { "SAF folder permission expired; choose the workspace folder again" }
        return DocumentFile.fromTreeUri(context, uri) ?: error("SAF workspace is unavailable")
    }

    private fun isExcludedMirrorPath(rel: String): Boolean =
        rel.split('/').any { it in EXCLUDED_MIRROR_DIRECTORIES || it.endsWith(".tmp") }

    private fun requireSafe(rel: String) {
        require(rel.isNotBlank() && rel.length <= 1024 && !rel.startsWith("/") &&
            !rel.contains('\\') && rel.split('/').all { it.isNotBlank() && it != "." && it != ".." &&
                it.length <= 255 && it.none { c -> c.code < 32 || c.code == 127 } }) {
            "Unsafe path in SAF execution workspace"
        }
    }

    private fun safeLocal(root: File, rel: String): File {
        requireSafe(rel)
        val rootPath = root.canonicalFile.toPath()
        var unresolved = root.absoluteFile
        for (segment in rel.split('/')) {
            unresolved = File(unresolved, segment)
            require(!unresolved.isSymbolicLink()) { "Symbolic links are not allowed in SAF execution mirror: $rel" }
        }
        val file = unresolved.canonicalFile
        require(file.toPath().startsWith(rootPath) && file.toPath() != rootPath) {
            "Execution mirror path escapes workspace"
        }
        return file
    }

    private fun File.isSymbolicLink(): Boolean = try { java.nio.file.Files.isSymbolicLink(toPath()) } catch (_: Throwable) { false }

    private data class SafDocument(val uri: Uri, val mimeType: String?) {
        val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
        val isFile: Boolean get() = !isDirectory && !mimeType.isNullOrBlank()
    }

    /** Looks up one child through a cursor; never calls DocumentFile.findFile/listFiles(). */
    private fun findChild(
        context: Context,
        treeUri: Uri,
        parentDocumentId: String,
        displayName: String
    ): SafDocument? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
            ?: error("SAF provider returned no child cursor while resolving $displayName")
        cursor.use { rows ->
            val idIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val typeIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            require(idIndex >= 0 && nameIndex >= 0 && typeIndex >= 0) {
                "SAF provider omitted required columns while resolving $displayName"
            }
            var found: SafDocument? = null
            var scannedEntries = 0
            while (rows.moveToNext()) {
                scannedEntries++
                require(scannedEntries <= MAX_TREE_ENTRIES) {
                    "SAF path lookup exceeds the $MAX_TREE_ENTRIES entry limit"
                }
                val name = rows.getString(nameIndex).orEmpty()
                if (name != displayName) continue
                val documentId = rows.getString(idIndex)
                    ?: error("SAF provider returned a child without a document ID")
                require(found == null) { "SAF provider returned duplicate document names: $displayName" }
                val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                found = SafDocument(uri, rows.getString(typeIndex))
            }
            return found
        }
    }

    private fun resolve(context: Context, treeUri: Uri, rel: String): SafDocument? {
        requireSafe(rel)
        var parentId = DocumentsContract.getTreeDocumentId(treeUri)
        val segments = rel.split('/')
        var result: SafDocument? = null
        segments.forEachIndexed { index, segment ->
            val child = findChild(context, treeUri, parentId, segment) ?: return null
            if (index < segments.lastIndex) {
                require(child.isDirectory) { "SAF path component is not a directory: $segment" }
                parentId = DocumentsContract.getDocumentId(child.uri)
            }
            result = child
        }
        return result
    }

    private fun createFile(context: Context, treeUri: Uri, rel: String): Uri {
        requireSafe(rel)
        val segments = rel.split('/')
        var parentId = DocumentsContract.getTreeDocumentId(treeUri)
        for (segment in segments.dropLast(1)) {
            val found = findChild(context, treeUri, parentId, segment)
            val directory = if (found == null) {
                DocumentsContract.createDocument(
                    context.contentResolver,
                    DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    segment
                ) ?: error("Cannot create SAF directory: $segment")
            } else {
                require(found.isDirectory) { "SAF path component is not a directory: $segment" }
                found.uri
            }
            parentId = DocumentsContract.getDocumentId(directory)
        }
        val leaf = segments.last()
        require(findChild(context, treeUri, parentId, leaf) == null) { "SAF destination already exists: $rel" }
        return DocumentsContract.createDocument(
            context.contentResolver,
            DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId),
            "application/octet-stream",
            leaf
        ) ?: error("Cannot create SAF file: $rel")
    }

    private fun writeAndVerify(
        context: Context,
        documentUri: Uri,
        label: String,
        bytes: ByteArray,
        expectedOriginalHash: String
    ) {
        require(bytes.size.toLong() <= MAX_FILE_BYTES) { "SAF output exceeds the 64 MB per-file limit" }
        val oldBytes = context.contentResolver.openInputStream(documentUri)?.use {
            readBounded(it, MAX_FILE_BYTES, "existing SAF file $label")
        } ?: error("Cannot read existing SAF document before writing: $label")
        // Recheck immediately before mutation. Another app/provider client may have changed
        // the document after the earlier conflict-check read in syncOut().
        require(sha(oldBytes) == expectedOriginalHash) {
            "SAF file changed during export preflight; refusing to overwrite: $label"
        }
        try {
            val output = context.contentResolver.openOutputStream(documentUri, "wt")
                ?: error("Cannot open SAF output stream: $label")
            output.use { it.write(bytes); it.flush() }
            val actual = context.contentResolver.openInputStream(documentUri)?.use {
                readBounded(it, MAX_FILE_BYTES, "SAF verification $label")
            } ?: error("Cannot verify SAF write: $label")
            require(sha(actual) == sha(bytes)) { "SAF write verification failed: $label" }
        } catch (failure: Throwable) {
            // The original bytes were read before writing; never silently skip rollback.
            try {
                val restore = context.contentResolver.openOutputStream(documentUri, "wt")
                    ?: error("SAF rollback could not open output stream")
                restore.use { it.write(oldBytes); it.flush() }
                val restored = context.contentResolver.openInputStream(documentUri)?.use {
                    readBounded(it, MAX_FILE_BYTES, "SAF rollback verification $label")
                } ?: error("SAF rollback could not verify restored file")
                require(sha(restored) == sha(oldBytes)) { "SAF rollback verification failed" }
            } catch (rollback: Throwable) {
                throw IllegalStateException(
                    "SAF write failed (${failure.message}); rollback also failed (${rollback.message})",
                    failure
                )
            }
            throw failure
        }
    }

    /** Incremental, depth- and entry-bounded traversal of the private mirror. */
    private fun enumerateLocalFiles(root: File): List<File> {
        require(!root.isSymbolicLink()) { "SAF execution mirror root cannot be a symbolic link" }
        val result = ArrayList<File>()
        var entries = 0
        fun walk(directory: File, prefix: String, depth: Int) {
            require(depth <= MAX_TREE_DEPTH) { "Execution mirror exceeds the $MAX_TREE_DEPTH directory-depth limit" }
            java.nio.file.Files.newDirectoryStream(directory.toPath()).use { children ->
                for (path in children) {
                    entries++
                    require(entries <= MAX_TREE_ENTRIES) { "Execution mirror exceeds the $MAX_TREE_ENTRIES entry limit" }
                    val child = path.toFile()
                    val rel = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                    requireSafe(rel)
                    if (child.name in EXCLUDED_MIRROR_DIRECTORIES || child.name.endsWith(".tmp")) continue
                    require(!child.isSymbolicLink()) { "Execution mirror contains a symbolic link: $rel" }
                    if (child.isDirectory) {
                        walk(child, rel, depth + 1)
                    } else if (child.isFile) {
                        if (child.name == MANIFEST || child.name.endsWith(".codespace-tmp") || child.name.endsWith(".tmp")) continue
                        result.add(child)
                        require(result.size <= MAX_FILES) { "Execution output exceeds $MAX_FILES files" }
                    } else {
                        error("Execution mirror contains an unsupported filesystem entry: $rel")
                    }
                }
            }
        }
        walk(root, "", 0)
        return result
    }

    private fun atomicLocalWrite(target: File, bytes: ByteArray) {
        require(bytes.size.toLong() <= MAX_FILE_BYTES) { "Local mirror write exceeds the 64 MB per-file limit" }
        val parent = target.parentFile ?: error("Execution mirror target has no parent directory")
        require(!parent.isSymbolicLink()) { "Execution mirror parent cannot be a symbolic link" }
        val temp = java.nio.file.Files.createTempFile(parent.toPath(), target.name.take(48).padEnd(3, '_') + ".", ".codespace-tmp").toFile()
        try {
            FileOutputStream(temp).use { output -> output.write(bytes); output.fd.sync() }
            require(temp.inputStream().use { sha(readBounded(it, MAX_FILE_BYTES, "local mirror verification ${target.name}")) } == sha(bytes)) {
                "Local mirror write verification failed: ${target.name}"
            }
            // SAF does not expose portable POSIX mode bits. Restore executable permission for
            // conventional project launchers so Android builds can invoke `./gradlew` or `./mvnw`.
            val executable = target.canExecute() || target.name in setOf("gradlew", "mvnw", "configure", "autogen.sh") ||
                target.extension.lowercase() in setOf("sh", "run", "command")
            if (executable) temp.setExecutable(true, false)
            try {
                java.nio.file.Files.move(temp.toPath(), target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (failure: Throwable) {
            temp.delete()
            throw failure
        }
    }

    private fun readManifest(file: File): MutableMap<String, String> {
        require(!file.isSymbolicLink()) { "SAF execution manifest cannot be a symbolic link" }
        if (!file.exists()) return mutableMapOf()
        require(file.isFile) { "SAF execution manifest is invalid" }
        val text = file.inputStream().use { readBounded(it, MAX_MANIFEST_BYTES, "SAF execution manifest") }
            .toString(Charsets.UTF_8)
        val obj = JSONObject(text)
        val out = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            requireSafe(key)
            val hash = obj.optString(key, "")
            require(hash.matches(Regex("^[a-f0-9]{64}$"))) { "SAF execution manifest contains an invalid hash" }
            out[key] = hash
        }
        return out
    }

    private fun writeManifest(file: File, map: Map<String, String>) {
        require(!file.isSymbolicLink()) { "SAF execution manifest cannot be a symbolic link" }
        val obj = JSONObject()
        map.forEach { (key, hash) -> requireSafe(key); obj.put(key, hash) }
        val parent = file.parentFile ?: error("SAF execution manifest has no parent directory")
        require(!parent.isSymbolicLink()) { "SAF execution manifest directory cannot be a symbolic link" }
        val manifestBytes = obj.toString().toByteArray(Charsets.UTF_8)
        require(manifestBytes.size.toLong() <= MAX_MANIFEST_BYTES) { "SAF execution manifest exceeds the 16 MB metadata limit" }
        val temp = java.nio.file.Files.createTempFile(parent.toPath(), MANIFEST + ".", ".tmp").toFile()
        try {
            FileOutputStream(temp).use { output ->
                output.write(manifestBytes)
                output.fd.sync()
            }
            try {
                java.nio.file.Files.move(temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Throwable) {
                java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (failure: Throwable) {
            temp.delete()
            throw IllegalStateException("Cannot finalize SAF execution manifest", failure)
        }
    }

    private fun hashLocalBounded(file: File, label: String): String =
        file.inputStream().use { sha(readBounded(it, MAX_FILE_BYTES, "local mirror file $label")) }

    /** Reads actual stream bytes under a hard cap; provider-reported DocumentFile.length() is only a hint. */
    private fun readBounded(input: java.io.InputStream, limit: Long, label: String): ByteArray {
        val output = java.io.ByteArrayOutputStream(minOf(limit, 64L * 1024L).toInt())
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val single = input.read()
                if (single < 0) break
                total++
                require(total <= limit) { "$label exceeds the ${limit / (1024L * 1024L)} MB transfer limit" }
                output.write(single)
                continue
            }
            total += count
            require(total <= limit) { "$label exceeds the ${limit / (1024L * 1024L)} MB transfer limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    private fun conflict(path: String, reason: String) =
        JSONObject().put("path", path).put("reason", reason)
}
