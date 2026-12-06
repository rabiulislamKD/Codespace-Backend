package com.codespace.android

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Workspace adapter for the Android-local OpenCode CLI.
 *
 *  - Device-storage workspace (workspace_dir): a real POSIX path exists and, with
 *    MANAGE_EXTERNAL_STORAGE, the CLI subprocess can access it directly.
 *  - SAF tree workspace (workspace_tree_uri): content:// URIs have no POSIX path. We maintain a
 *    managed local mirror under the shared Termux-readable staging dir, sync files INTO it before a run and sync
 *    OpenCode's changes BACK with conflict detection (never overwrite a newer user change).
 *  - All reads/writes use the SAF helpers, so SAF permission grants and traversal protection are
 *    preserved; binaries are copied byte-for-byte and text is UTF-8.
 */
internal object AndroidOpenCodeWorkspace {
    private const val TAG = "AndroidOpenCodeWS"
    private const val MANIFEST = ".opencode-sync.json"

    data class Resolved(val posixPath: String?, val mirror: Boolean, val reason: String)

    data class Conflict(val path: String, val reason: String)

    /** Resolve the active workspace to a POSIX path usable by a CLI subprocess. */
    fun resolve(context: Context, treeUri: String?, deviceDir: String?): Resolved {
        // Phase 24: the UI treats a persisted SAF tree as authoritative. Legacy state can leave
        // both prefs populated; preferring deviceDir here made the CLI run in a different folder
        // from the one shown in CodeSpace. Normal pickers clear the other pref.
        if (!treeUri.isNullOrBlank()) {
            // Best-effort: some SAF tree URIs map to a shared-storage path.
            directPathFromTreeUri(context, treeUri)?.let { return Resolved(it, false, "saf-direct") }
            return Resolved(null, true, "saf-mirror")
        }
        if (!deviceDir.isNullOrBlank()) {
            val f = File(deviceDir)
            if (f.isDirectory) return Resolved(f.canonicalPath, false, "device-storage")
        }
        return Resolved(null, false, "no-workspace")
    }

    /** Map a com.android.externalstorage tree URI to /storage/emulated/0/<path> where possible. */
    private fun directPathFromTreeUri(context: Context, uriStr: String): String? {
        return try {
            val uri = Uri.parse(uriStr)
            if (uri.authority != "com.android.externalstorage.documents") return null
            val docId = DocumentsContract.getTreeDocumentId(uri) ?: return null
            val parts = docId.split(":", limit = 2)
            if (parts.size != 2) return null
            val storage = parts[0]
            val rel = parts[1].trim('/')
            if (storage.equals("primary", true)) {
                val f = File("/storage/emulated/0", rel)
                if (f.isDirectory) return f.canonicalPath
            }
            // Some devices expose removable storage as the root directly.
            val f = File("/storage/$storage", rel)
            if (f.isDirectory) return f.canonicalPath
            null
        } catch (_: Throwable) { null }
    }

    /**
     * Mirror root must be readable/writable by the Termux process (different UID). App-private
     * filesDir is not accessible to Termux, so we use the shared Downloads/.codespace-opencode
     * staging directory (hidden, both apps have storage permission).
     */
    private fun mirrorRoot(context: Context): File = File(AndroidOpenCodeRuntime.stagingDir(context), "workspace").apply { mkdirs() }

    private fun sha(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(bytes)
        return d.joinToString("") { "%02x".format(it) }
    }

    private fun manifestIsValid(root: File): Boolean {
        val f = File(root, MANIFEST)
        if (!f.exists()) return true
        if (!f.isFile) return false
        return try {
            val obj = JSONObject(f.readText(Charsets.UTF_8))
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val hash = obj.optString(key, "")
                if (!isSafeRelativePath(key) || !hash.matches(Regex("^[a-fA-F0-9]{64}$"))) return false
            }
            true
        } catch (_: Throwable) { false }
    }

    private fun readManifest(root: File): MutableMap<String, String> {
        val f = File(root, MANIFEST)
        if (!f.isFile) return mutableMapOf()
        val map = mutableMapOf<String, String>()
        val obj = JSONObject(f.readText(Charsets.UTF_8))
        obj.keys().forEach { map[it] = obj.getString(it) }
        return map
    }

    private fun writeManifest(root: File, map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            require(isSafeRelativePath(k) && v.matches(Regex("^[a-fA-F0-9]{64}$"))) { "Invalid sync manifest entry" }
            obj.put(k, v)
        }
        val target = File(root, MANIFEST)
        val temp = File(root, MANIFEST + ".tmp")
        temp.writeText(obj.toString(), Charsets.UTF_8)
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Throwable) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    private fun isSafeRelativePath(rel: String): Boolean {
        if (rel.isBlank() || rel.startsWith("/") || rel.startsWith("\\")) return false
        val parts = rel.replace('\\', '/').split('/')
        return parts.isNotEmpty() && parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\u0000') }
    }

    private fun walkSaf(context: Context, treeUri: String): Pair<Map<String, DocumentFile>, List<String>> {
        val result = mutableMapOf<String, DocumentFile>()
        val errors = mutableListOf<String>()
        try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            if (tree == null) return Pair(result, listOf("SAF tree unavailable"))
            fun walk(dir: DocumentFile, rel: String) {
                val children = try { dir.listFiles() } catch (t: Throwable) {
                    errors.add("${rel.ifBlank { "." }}: cannot list directory (${t.message ?: "unknown error"})")
                    return
                }
                for (child in children) {
                    val name = child.name
                    if (name == null) {
                        errors.add("${rel.ifBlank { "." }}: entry has no name")
                        continue
                    }
                    if (name == MANIFEST) continue
                    val path = if (rel.isEmpty()) name else "$rel/$name"
                    if (!isSafeRelativePath(path)) {
                        errors.add("$path: unsafe path")
                        continue
                    }
                    if (child.isDirectory) walk(child, path)
                    else if (child.isFile) result[path] = child
                }
            }
            walk(tree, "")
        } catch (t: Throwable) {
            errors.add("SAF traversal failed: ${t.message ?: t.javaClass.simpleName}")
        }
        return Pair(result, errors)
    }

    /** Incremental refresh: preserve the active mirror and all un-synced local edits. */
    @Synchronized
    fun syncIn(context: Context, treeUri: String): JSONObject {
        val root = mirrorRoot(context)
        if (!root.isDirectory && !root.mkdirs()) {
            return JSONObject().put("ok", false).put("error", "Could not create workspace mirror")
        }
        if (!manifestIsValid(root)) {
            return JSONObject().put("ok", false).put("error", "Sync manifest is corrupt; refusing to overwrite workspace data")
        }
        val baseline = try { readManifest(root) } catch (t: Throwable) {
            return JSONObject().put("ok", false).put("error", "Could not read sync manifest: ${t.message}")
        }
        val (files, traversalErrors) = walkSaf(context, treeUri)
        if (traversalErrors.isNotEmpty() && files.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Could not safely enumerate SAF workspace")
                .put("errors", org.json.JSONArray(traversalErrors))
        }
        val nextBaseline = baseline.toMutableMap()
        val conflicts = mutableListOf<Conflict>()
        val errors = traversalErrors.toMutableList()
        var copied = 0
        for ((rel, doc) in files) {
            val incoming = try {
                val input = context.contentResolver.openInputStream(doc.uri)
                    ?: throw IllegalStateException("SAF provider returned no input stream")
                input.use { it.readBytes() }
            } catch (t: Throwable) {
                errors.add("$rel: read failed (${t.message ?: "unknown error"})")
                continue
            }
            val incomingHash = sha(incoming)
            val local = File(root, rel)
            val previous = baseline[rel]
            val localHash = if (local.isFile) try { sha(local.readBytes()) } catch (_: Throwable) { null } else null
            if (local.exists() && !local.isFile) {
                conflicts.add(Conflict(rel, "mirror destination is not a regular file"))
                continue
            }
            if (local.isFile && previous == null && localHash != incomingHash) {
                conflicts.add(Conflict(rel, "existing mirror file has no trusted baseline"))
                continue
            }
            if (local.isFile && previous != null && localHash != previous && localHash != incomingHash) {
                conflicts.add(Conflict(rel, "mirror file has local changes; SAF version was not imported"))
                continue
            }
            if (!local.isFile || localHash != incomingHash) {
                try {
                    local.parentFile?.mkdirs()
                    val temp = File(local.parentFile, local.name + ".codespace-sync-tmp")
                    temp.writeBytes(incoming)
                    try {
                        Files.move(temp.toPath(), local.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: Throwable) {
                        temp.copyTo(local, overwrite = true)
                        temp.delete()
                    }
                    copied++
                } catch (t: Throwable) {
                    errors.add("$rel: mirror write failed (${t.message ?: "unknown error"})")
                    continue
                }
            }
            nextBaseline[rel] = incomingHash
        }
        // Never delete mirror files automatically when a source-side deletion is observed.
        for ((rel, oldHash) in baseline) {
            if (!files.containsKey(rel)) {
                val local = File(root, rel)
                if (local.isFile) {
                    val localHash = try { sha(local.readBytes()) } catch (_: Throwable) { null }
                    val reason = if (localHash == oldHash) "file was deleted from SAF; mirror copy preserved" else "file was deleted from SAF but has local changes; mirror copy preserved"
                    conflicts.add(Conflict(rel, reason))
                }
                // Keep the old baseline as a tombstone: an unchanged mirror copy must not
                // silently recreate a file the user intentionally deleted from SAF.
            }
        }
        try { writeManifest(root, nextBaseline) } catch (t: Throwable) {
            return JSONObject().put("ok", false).put("error", "Could not persist sync manifest: ${t.message}")
        }
        val conflictJson = org.json.JSONArray()
        conflicts.forEach { conflictJson.put(JSONObject().put("path", it.path).put("reason", it.reason)) }
        return JSONObject().put("ok", errors.isEmpty() && conflicts.isEmpty())
            .put("files", files.size).put("copied", copied).put("path", root.absolutePath)
            .put("conflicts", conflictJson).put("errors", org.json.JSONArray(errors))
    }

    /** Sync changed mirror files back only after verifying the SAF baseline. */
    @Synchronized
    fun syncOut(context: Context, treeUri: String): JSONObject {
        val root = mirrorRoot(context)
        if (!manifestIsValid(root)) {
            return JSONObject().put("ok", false).put("error", "Sync manifest is corrupt; refusing to write to SAF workspace")
        }
        val baseline = try { readManifest(root) } catch (t: Throwable) {
            return JSONObject().put("ok", false).put("error", "Could not read sync manifest: ${t.message}")
        }
        val conflicts = mutableListOf<Conflict>()
        val errors = mutableListOf<String>()
        val nextBaseline = baseline.toMutableMap()
        var written = 0
        val tree = try { DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) } catch (_: Throwable) { null }
            ?: return JSONObject().put("ok", false).put("error", "SAF tree unavailable")
        for ((rel, baseHash) in baseline) {
            if (!isSafeRelativePath(rel)) {
                conflicts.add(Conflict(rel, "unsafe manifest path"))
                continue
            }
            val local = File(root, rel)
            if (!local.isFile) continue
            val newBytes = try { local.readBytes() } catch (t: Throwable) {
                errors.add("$rel: mirror read failed (${t.message ?: "unknown error"})")
                continue
            }
            if (sha(newBytes) == baseHash) continue
            val doc = resolveDoc(tree, rel)
            var target: DocumentFile? = doc
            if (doc == null) {
                target = createDoc(context, tree, rel)
                if (target == null) {
                    conflicts.add(Conflict(rel, "could not create target in SAF folder"))
                    continue
                }
            } else {
                if (!doc.isFile) {
                    conflicts.add(Conflict(rel, "SAF target exists but is not a file"))
                    continue
                }
                val currentHash = try {
                    val input = context.contentResolver.openInputStream(doc.uri)
                        ?: throw IllegalStateException("SAF provider returned no input stream")
                    input.use { sha(it.readBytes()) }
                } catch (t: Throwable) {
                    conflicts.add(Conflict(rel, "could not verify existing SAF file: ${t.message ?: "read failed"}"))
                    continue
                }
                if (currentHash != baseHash) {
                    conflicts.add(Conflict(rel, "changed in Android folder while OpenCode ran"))
                    continue
                }
            }
            try {
                val output = context.contentResolver.openOutputStream(target!!.uri, "wt")
                    ?: throw IllegalStateException("SAF provider returned no output stream")
                output.use { it.write(newBytes); it.flush() }
                nextBaseline[rel] = sha(newBytes)
                written++
            } catch (t: Throwable) {
                conflicts.add(Conflict(rel, "write failed: ${t.message ?: "unknown error"}"))
            }
        }
        // OpenCode-created files have no baseline entry. Export them only when the SAF path is
        // confirmed absent; never overwrite an untracked existing Android file.
        val localFiles = try { root.walkTopDown().filter { it.isFile && it.name != MANIFEST && !it.name.endsWith(".codespace-sync-tmp") }.toList() }
            catch (t: Throwable) { errors.add("Could not enumerate mirror files: ${t.message}"); emptyList() }
        for (local in localFiles) {
            val rel = root.toPath().relativize(local.toPath()).toString().replace(File.separatorChar, '/')
            if (!isSafeRelativePath(rel) || baseline.containsKey(rel)) continue
            val existing = resolveDoc(tree, rel)
            if (existing != null) {
                conflicts.add(Conflict(rel, "untracked mirror file collides with an existing SAF entry"))
                continue
            }
            val bytes = try { local.readBytes() } catch (t: Throwable) {
                errors.add("$rel: mirror read failed (${t.message ?: "unknown error"})")
                continue
            }
            val target = createDoc(context, tree, rel)
            if (target == null) {
                conflicts.add(Conflict(rel, "could not create new SAF file"))
                continue
            }
            try {
                val output = context.contentResolver.openOutputStream(target.uri, "wt")
                    ?: throw IllegalStateException("SAF provider returned no output stream")
                output.use { it.write(bytes); it.flush() }
                nextBaseline[rel] = sha(bytes)
                written++
            } catch (t: Throwable) {
                conflicts.add(Conflict(rel, "new file write failed: ${t.message ?: "unknown error"}"))
            }
        }
        try { writeManifest(root, nextBaseline) } catch (t: Throwable) {
            errors.add("Could not update sync manifest: ${t.message ?: "unknown error"}")
        }
        val arr = org.json.JSONArray()
        conflicts.forEach { arr.put(JSONObject().put("path", it.path).put("reason", it.reason)) }
        return JSONObject().put("ok", errors.isEmpty() && conflicts.isEmpty())
            .put("written", written).put("conflicts", arr).put("errors", org.json.JSONArray(errors))
    }

    private fun resolveDoc(tree: DocumentFile, rel: String): DocumentFile? {
        if (!isSafeRelativePath(rel)) return null
        var node = tree
        val segs = rel.split('/')
        for (i in segs.indices) {
            node = node.findFile(segs[i]) ?: return null
        }
        return node
    }

    private fun createDoc(context: Context, tree: DocumentFile, rel: String): DocumentFile? {
        if (!isSafeRelativePath(rel)) return null
        val segs = rel.split('/')
        var node = tree
        for (i in segs.indices) {
            val name = segs[i]
            val found = node.findFile(name)
            if (found != null) { node = found; continue }
            node = if (i == segs.lastIndex) node.createFile("application/octet-stream", name) ?: return null
                   else node.createDirectory(name) ?: return null
        }
        return node
    }

    fun mirrorPath(context: Context): String = mirrorRoot(context).absolutePath
}
