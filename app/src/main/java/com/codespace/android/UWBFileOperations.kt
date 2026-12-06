package com.codespace.android

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * File operations for the Universal Workspace Bridge.
 * Works in both MainActivity (with UI approval) and Service (headless) contexts.
 */
class UWBFileOperations(
    private val context: Context,
    private val contentResolver: ContentResolver,
    private val workspaceRootUri: Uri,
    private val approvalCallback: ApprovalCallback? = null,
    private val historyCallback: HistoryCallback? = null
) {

    private val safRoot: DocumentFile by lazy {
        DocumentFile.fromTreeUri(context, workspaceRootUri)
            ?: throw IllegalStateException("Cannot open workspace root: $workspaceRootUri")
    }

    private val pendingWrites = ConcurrentHashMap<String, PendingWrite>()
    private val operationCounter = AtomicLong(0)
    private val uiHandler = Handler(Looper.getMainLooper())
    private val approvalExecutor = Executors.newSingleThreadExecutor()

    // Callbacks for MainActivity integration (optional)
    interface ApprovalCallback {
        fun requestApproval(title: String, message: String): CompletableFuture<Boolean>
    }

    interface HistoryCallback {
        fun pushHistory(path: String, existed: Boolean, previousContent: String?)
    }

    // ============================================================
    // Public API - UWP Operations
    // ============================================================

    /**
     * List directory contents
     */
    fun listFiles(params: JSONObject): JSONObject {
        val path = params.optString("path", ".")
        val recursive = params.optBoolean("recursive", false)
        val maxDepth = params.optInt("maxDepth", 3)
        val includeHidden = params.optBoolean("includeHidden", false)
        val filter = params.optString("filter", null)

        val dir = resolvePath(path)
        require(dir.isDirectory) { "Not a directory: $path" }

        val entries = JSONArray()
        var count = 0
        val maxEntries = 1000

        fun walk(folder: DocumentFile, prefix: String, depth: Int) {
            if (count >= maxEntries) return
            if (depth > maxDepth) return

            folder.listFiles()?.sortedBy { (it.name ?: "").lowercase() }?.forEach { child ->
                if (count >= maxEntries) return
                val name = child.name ?: return@forEach
                if (!includeHidden && name.startsWith(".")) return@forEach
                if (filter != null && !name.matches(Regex(filter.replace(".", "\\.").replace("*", ".*")))) return@forEach

                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                entries.put(JSONObject().apply {
                    put("name", name)
                    put("type", UWBProtocol.getEntryType(child))
                    put("size", child.length())
                    put("mtime", child.lastModified())
                    put("mode", UWBProtocol.getFileMode(child))
                })
                count++

                if (recursive && child.isDirectory && depth < maxDepth) {
                    walk(child, rel, depth + 1)
                }
            }
        }

        walk(dir, "", 0)

        return JSONObject().apply {
            put("entries", entries)
            put("truncated", count >= maxEntries)
            put("totalCount", count)
        }
    }

    /**
     * Read file content
     */
    fun readFile(params: JSONObject): JSONObject {
        val path = params.optString("path", "")
        val offset = params.optLong("offset", 0)
        val length = params.optLong("length", -1)
        val encoding = params.optString("encoding", UWBProtocol.Encoding.UTF8)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val doc = resolvePath(path)
        require(doc.isFile) { "Not a file: $path" }

        val fileSize = doc.length()
        require(fileSize <= UWBProtocol.Limits.MAX_FILE_SIZE) {
            "File too large: ${fileSize} bytes (max ${UWBProtocol.Limits.MAX_FILE_SIZE})"
        }

        val readLength = if (length > 0) length.coerceAtMost(fileSize - offset) else fileSize - offset
        require(offset >= 0 && offset < fileSize) { "Invalid offset: $offset" }
        require(readLength > 0) { "Nothing to read at offset $offset" }

        val inputStream = contentResolver.openInputStream(doc.uri)
            ?: throw IllegalStateException("Could not open file for reading: $path")

        try {
            var skipped = 0L
            while (skipped < offset) {
                val n = inputStream.skip(offset - skipped)
                if (n <= 0) break
                skipped += n
            }

            val buffer = ByteArray(readLength.toInt())
            var totalRead = 0
            while (totalRead < readLength) {
                val n = inputStream.read(buffer, totalRead, readLength.toInt() - totalRead)
                if (n <= 0) break
                totalRead += n
            }

            val content = when (encoding) {
                UWBProtocol.Encoding.BASE64 -> android.util.Base64.encodeToString(buffer.copyOf(totalRead), android.util.Base64.NO_WRAP)
                UWBProtocol.Encoding.HEX -> buffer.copyOf(totalRead).joinToString("") { "%02x".format(it) }
                else -> String(buffer, 0, totalRead, StandardCharsets.UTF_8)
            }

            return JSONObject().apply {
                put("content", content)
                put("encoding", encoding)
                put("size", totalRead)
                put("truncated", totalRead < readLength)
                put("mtime", doc.lastModified())
            }
        } finally {
            inputStream.close()
        }
    }

    /**
     * Write file content (create or overwrite)
     */
    fun writeFile(params: JSONObject): JSONObject {
        val path = params.optString("path", "")
        val content = params.optString("content", "")
        val encoding = params.optString("encoding", UWBProtocol.Encoding.UTF8)
        val createDirs = params.optBoolean("createDirs", true)
        val atomic = params.optBoolean("atomic", true)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val bytes = when (encoding) {
            UWBProtocol.Encoding.BASE64 -> android.util.Base64.decode(content, android.util.Base64.NO_WRAP)
            UWBProtocol.Encoding.HEX -> content.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            else -> content.toByteArray(StandardCharsets.UTF_8)
        }

        require(bytes.size <= UWBProtocol.Limits.MAX_FILE_SIZE) {
            "File too large: ${bytes.size} bytes (max ${UWBProtocol.Limits.MAX_FILE_SIZE})"
        }

        // Request approval if callback available (for MainActivity context)
        if (approvalCallback != null) {
            val approved = requestApprovalSync("Write ${if (encoding != UWBProtocol.Encoding.UTF8) "binary" else "text"} file",
                "$path (${bytes.size} bytes)")
            if (!approved) throw SecurityException("Write permission denied")
        }

        val (parent, name) = getParentAndName(path, createDirs)
        val existing = parent.findFile(name)

        // Backup for potential undo
        var previousContent: String? = null
        if (existing != null && existing.isFile && existing.length() <= 400_000L) {
            previousContent = contentResolver.openInputStream(existing.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }

        val target = if (atomic && existing != null) {
            val tempName = ".$name.tmp.${System.currentTimeMillis()}"
            val tempFile = parent.createFile("application/octet-stream", tempName)
                ?: throw IllegalStateException("Could not create temp file")
            writeBytes(tempFile, bytes)
            require(tempFile.renameTo(name)) { "Could not rename temp file to $name" }
            tempFile
        } else {
            val file = existing ?: parent.createFile("application/octet-stream", name)
                ?: throw IllegalStateException("Could not create file: $name")
            writeBytes(file, bytes)
            file
        }

        // Record in history for undo
        historyCallback?.pushHistory(path, existing != null, previousContent)

        return JSONObject().apply {
            put("bytesWritten", bytes.size)
            put("path", path)
            put("mtime", target.lastModified())
        }
    }

    /**
     * Create new file (fails if exists)
     */
    fun createFile(params: JSONObject): JSONObject {
        val path = params.optString("path", "")
        val content = params.optString("content", "")
        val encoding = params.optString("encoding", UWBProtocol.Encoding.UTF8)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val (parent, name) = getParentAndName(path, true)
        require(parent.findFile(name) == null) { "File already exists: $path" }

        val bytes = when (encoding) {
            UWBProtocol.Encoding.BASE64 -> android.util.Base64.decode(content, android.util.Base64.NO_WRAP)
            UWBProtocol.Encoding.HEX -> content.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            else -> content.toByteArray(StandardCharsets.UTF_8)
        }

        require(bytes.size <= UWBProtocol.Limits.MAX_FILE_SIZE) {
            "File too large: ${bytes.size} bytes"
        }

        val file = parent.createFile("application/octet-stream", name)
            ?: throw IllegalStateException("Could not create file: $name")
        writeBytes(file, bytes)

        historyCallback?.pushHistory(path, false, null)

        return JSONObject().apply {
            put("created", true)
            put("path", path)
        }
    }

    /**
     * Create directory (mkdir -p)
     */
    fun createDirectory(params: JSONObject): JSONObject {
        val path = params.optString("path", "")
        val recursive = params.optBoolean("recursive", true)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        if (approvalCallback != null) {
            val approved = requestApprovalSync("Create folder", path)
            if (!approved) throw SecurityException("Folder creation denied")
        }

        var current = safRoot
        val parts = UWBProtocol.normalizePath(path).split('/').filter { it.isNotBlank() }

        for (part in parts) {
            val next = current.findFile(part)
            if (next != null) {
                require(next.isDirectory) { "Path component is not a directory: $part" }
                current = next
            } else {
                val created = current.createDirectory(part)
                    ?: throw IllegalStateException("Could not create directory: $part")
                current = created
            }
        }

        return JSONObject().apply {
            put("created", true)
            put("path", path)
        }
    }

    /**
     * Rename or move file/directory
     */
    fun renameFile(params: JSONObject): JSONObject {
        val from = params.optString("from", "")
        val to = params.optString("to", "")
        val overwrite = params.optBoolean("overwrite", false)

        require(from.isNotBlank() && to.isNotBlank()) { "Missing from/to parameters" }
        require(UWBProtocol.isSafePath(from, "") && UWBProtocol.isSafePath(to, "")) { "Unsafe path" }

        val source = resolvePath(from)
        require(source.uri != safRoot.uri) { "Cannot rename workspace root" }

        val (parent, name) = getParentAndName(to, true)
        require(source.parentFile?.uri == parent.uri) {
            "Moving between folders not supported by this document provider"
        }
        require(overwrite || parent.findFile(name) == null) { "Destination already exists: $to" }

        if (approvalCallback != null) {
            val approved = requestApprovalSync("Move or rename", "$from → $to")
            if (!approved) throw SecurityException("Rename denied")
        }

        val success = source.renameTo(name)
        require(success) { "Provider does not support rename for this item" }

        return JSONObject().apply {
            put("renamed", true)
            put("from", from)
            put("to", to)
        }
    }

    /**
     * Delete file or directory
     */
    fun deleteFile(params: JSONObject): JSONObject {
        val path = params.optString("path", "")
        val recursive = params.optBoolean("recursive", false)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val doc = resolvePath(path)
        require(doc.uri != safRoot.uri) { "Cannot delete workspace root" }

        if (doc.isDirectory && !recursive) {
            require(doc.listFiles().isEmpty()) { "Directory not empty: $path (use recursive: true)" }
        }

        if (approvalCallback != null) {
            val approved = requestApprovalSync("Delete ${if (doc.isDirectory) "folder" else "file"}", path)
            if (!approved) throw SecurityException("Delete denied")
        }

        // Backup for undo
        if (doc.isFile && doc.length() <= 400_000L) {
            val content = contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            if (content != null) historyCallback?.pushHistory(path, true, content)
        }

        val success = doc.delete()
        require(success) { "Could not delete: $path" }

        return JSONObject().apply {
            put("deleted", true)
            put("path", path)
        }
    }

    /**
     * Search files
     */
    fun searchFiles(params: JSONObject): JSONObject {
        val path = params.optString("path", ".")
        val rawQuery = params.optString("pattern", "").trim()
        val caseSensitive = params.optBoolean("caseSensitive", false)
        val requestedResults = params.optInt("maxResults", 60).coerceIn(1, 200)
        val fileType = params.optString("fileType", null)?.takeIf { it.isNotBlank() }
        val includeBinary = params.optBoolean("includeBinary", false)

        require(rawQuery.isNotEmpty() && rawQuery.length <= 200) { "Invalid search query" }

        val dir = resolvePath(path)
        require(dir.isDirectory) { "Not a directory: $path" }

        val result = WorkspaceContentSearch.search(
            root = SafWorkspaceSearchNode.fromDocument(contentResolver, workspaceRootUri, dir),
            rawQuery = rawQuery,
            options = WorkspaceSearchOptions(
                caseSensitive = caseSensitive,
                maxResults = requestedResults,
                fileType = fileType,
                includeBinary = includeBinary
            )
        )

        return JSONObject().apply {
            put("matches", JSONArray().apply { result.matches.forEach { put(it) } })
            put("truncated", result.truncated)
            put("filesScanned", result.filesScanned)
            put("bytesScanned", result.bytesScanned)
            put("directoriesScanned", result.directoriesScanned)
            put("entriesVisited", result.entriesVisited)
        }
    }

    /**
     * Get file metadata
     */
    fun getFileMetadata(params: JSONObject): JSONObject {
        val path = params.optString("path", "")

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val doc = resolvePath(path)

        val mimeType = when {
            doc.isDirectory -> "inode/directory"
            doc.name?.endsWith(".kt") == true -> "text/x-kotlin"
            doc.name?.endsWith(".java") == true -> "text/x-java"
            doc.name?.endsWith(".js") == true -> "text/javascript"
            doc.name?.endsWith(".ts") == true -> "text/typescript"
            doc.name?.endsWith(".py") == true -> "text/x-python"
            doc.name?.endsWith(".json") == true -> "application/json"
            doc.name?.endsWith(".xml") == true -> "application/xml"
            doc.name?.endsWith(".html") == true -> "text/html"
            doc.name?.endsWith(".css") == true -> "text/css"
            doc.name?.endsWith(".md") == true -> "text/markdown"
            else -> contentResolver.getType(doc.uri) ?: "application/octet-stream"
        }

        return JSONObject().apply {
            put("path", path)
            put("size", doc.length())
            put("mtime", doc.lastModified())
            put("ctime", doc.lastModified())
            put("mode", UWBProtocol.getFileMode(doc))
            put("isFile", doc.isFile)
            put("isDirectory", doc.isDirectory)
            put("isSymlink", false)
            put("mimeType", mimeType)
        }
    }

    /**
     * Stream file in chunks (for large files)
     */
    fun streamFile(params: JSONObject, onChunk: (ByteArray) -> Unit, onStart: (Long) -> Unit, onEnd: (String) -> Unit) {
        val path = params.optString("path", "")
        val chunkSize = params.optInt("chunkSize", UWBProtocol.Limits.DEFAULT_CHUNK_SIZE)
        val offset = params.optLong("offset", 0)
        val length = params.optLong("length", -1)

        require(path.isNotBlank()) { "Missing path parameter" }
        require(UWBProtocol.isSafePath(path, "")) { "Unsafe path: $path" }

        val doc = resolvePath(path)
        require(doc.isFile) { "Not a file: $path" }

        val fileSize = doc.length()
        val readLength = if (length > 0) length.coerceAtMost(fileSize - offset) else fileSize - offset
        require(offset >= 0 && offset < fileSize) { "Invalid offset: $offset" }
        require(readLength > 0) { "Nothing to read at offset $offset" }

        val inputStream = contentResolver.openInputStream(doc.uri)
            ?: throw IllegalStateException("Could not open file for streaming: $path")

        try {
            var skipped = 0L
            while (skipped < offset) {
                val n = inputStream.skip(offset - skipped)
                if (n <= 0) break
                skipped += n
            }

            onStart(fileSize)

            val buffer = ByteArray(chunkSize)
            var totalRead = 0L
            val digest = MessageDigest.getInstance("SHA-256")

            while (totalRead < readLength) {
                val toRead = (readLength - totalRead).coerceAtMost(chunkSize.toLong()).toInt()
                val n = inputStream.read(buffer, 0, toRead)
                if (n <= 0) break

                val chunk = buffer.copyOf(n)
                digest.update(chunk)
                onChunk(chunk)
                totalRead += n
            }

            val checksum = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) }
            onEnd(checksum)
        } finally {
            inputStream.close()
        }
    }

    // ============================================================
    // Internal Helpers
    // ============================================================

    fun resolvePath(path: String): DocumentFile {
        val normalized = UWBProtocol.normalizePath(path)
        if (normalized.isEmpty() || normalized == "." || normalized == "saf://workspace") {
            return safRoot
        }

        var rel = normalized
        if (rel.startsWith("saf://workspace/")) {
            rel = rel.removePrefix("saf://workspace/")
        }
        rel = rel.trimStart('/')

        val parts = rel.split('/')
        require(parts.size <= 64 && parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\\') && it.length <= 255 }) {
            "Invalid workspace path"
        }

        var node = safRoot
        for (part in parts) {
            node = node.findFile(part) ?: throw IllegalArgumentException("Path not found: $path")
        }
        return node
    }

    private fun getParentAndName(path: String, createDirs: Boolean): Pair<DocumentFile, String> {
        val normalized = UWBProtocol.normalizePath(path)
        val rel = if (normalized.startsWith("saf://workspace/")) normalized.removePrefix("saf://workspace/") else normalized
        val parts = rel.trimStart('/').split('/')
        require(parts.isNotEmpty()) { "Invalid path: $path" }

        val name = parts.last()
        val parentParts = parts.dropLast(1)

        var parent = safRoot
        for (part in parentParts) {
            val next = parent.findFile(part)
            if (next != null) {
                require(next.isDirectory) { "Path component is not a directory: $part" }
                parent = next
            } else if (createDirs) {
                parent = parent.createDirectory(part) ?: throw IllegalStateException("Could not create directory: $part")
            } else {
                throw IllegalArgumentException("Parent folder not found: ${parentParts.joinToString("/")}")
            }
        }

        return parent to name
    }

    private fun writeBytes(doc: DocumentFile, bytes: ByteArray) {
        val outputStream = contentResolver.openOutputStream(doc.uri, "wt")
            ?: throw IllegalStateException("Could not open file for writing: ${doc.name}")
        try {
            outputStream.write(bytes)
            outputStream.flush()
        } finally {
            outputStream.close()
        }
    }

    /**
     * Request approval synchronously (blocks until user responds or timeout)
     * Runs the dialog on UI thread via Handler.
     */
    private fun requestApprovalSync(title: String, message: String): Boolean {
        if (approvalCallback == null) return true // No callback = headless mode, allow

        val future = CompletableFuture<Boolean>()
        uiHandler.post {
            approvalCallback!!.requestApproval(title, message).whenComplete { result, error ->
                if (error != null) future.complete(false) else future.complete(result)
            }
        }
        try {
            return future.get(30, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Exception) {
            return false
        }
    }

    /**
     * Check if we have valid SAF permission for the workspace
     */
    fun checkPermission(): Boolean {
        return try {
            contentResolver.persistedUriPermissions.any { it.uri == workspaceRootUri && it.isReadPermission && it.isWritePermission }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Get workspace root display name
     */
    fun getWorkspaceLabel(): String {
        return safRoot.name ?: "Selected Android folder"
    }

    /**
     * Get workspace root virtual path
     */
    fun getWorkspacePath(): String {
        return "saf://workspace"
    }
}

/**
 * Pending write operation for offline queue
 */
data class PendingWrite(
    val id: Long,
    val path: String,
    val content: ByteArray,
    val encoding: String,
    val timestamp: Long = System.currentTimeMillis()
)