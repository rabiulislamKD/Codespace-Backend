package com.codespace.android

import android.util.Log
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Handles UWB protocol messages and routes to file operations.
 */
class UWBMessageHandler(
    private val fileOperations: UWBFileOperations,
    val authManager: UWBAuthManager
) {

    private val TAG = "UWBMessageHandler"
    private val requestCounter = AtomicLong(0)
    private val watchers = ConcurrentHashMap<String, Watcher>()
    private val watcherIdCounter = AtomicLong(0)

    /** Set by the service after the WebSocket server is created (used to push watch events). */
    @Volatile
    var server: UWBWebSocketServer? = null

    private val maxWatchers = 4
    // Directory watchers are long-lived. Match the four-worker pool with a four-watcher
    // cap so every accepted watcher is serviced immediately and cannot build a task backlog.
    private val executor = ThreadPoolExecutor(
        4, 4, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(4),
        { task -> Thread(task, "codespace-saf-watcher").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    /** Handle an incoming JSON-RPC request. */
    fun handleRequest(conn: UWBWebSocketServer.WSConnection, method: String, params: JSONObject, id: String): JSONObject {
        val startTime = System.currentTimeMillis()
        return try {
            when (method) {
                UWBProtocol.Method.AUTH_SESSION -> handleAuthSession(params)
                UWBProtocol.Method.AUTH_REFRESH -> handleAuthRefresh(params)
                UWBProtocol.Method.AUTH_REVOKE -> handleAuthRevoke(params)
                UWBProtocol.Method.BRIDGE_INFO -> handleBridgeInfo()

                UWBProtocol.Method.LIST_FILES -> fileOperations.listFiles(params)
                UWBProtocol.Method.READ_FILE -> fileOperations.readFile(params)
                UWBProtocol.Method.WRITE_FILE -> fileOperations.writeFile(params)
                UWBProtocol.Method.CREATE_FILE -> fileOperations.createFile(params)
                UWBProtocol.Method.CREATE_DIRECTORY -> fileOperations.createDirectory(params)
                UWBProtocol.Method.RENAME_FILE -> fileOperations.renameFile(params)
                UWBProtocol.Method.DELETE_FILE -> fileOperations.deleteFile(params)
                UWBProtocol.Method.SEARCH_FILES -> fileOperations.searchFiles(params)
                UWBProtocol.Method.GET_FILE_METADATA -> fileOperations.getFileMetadata(params)

                UWBProtocol.Method.WATCH_CHANGES -> handleWatchChanges(conn, params)
                UWBProtocol.Method.UNWATCH -> handleUnwatch(params)
                UWBProtocol.Method.BATCH_OPERATIONS -> handleBatchOperations(params)
                UWBProtocol.Method.PING -> handlePing(params)

                else -> UWBProtocol.createErrorResponse(id, UWBProtocol.ErrorCode.METHOD_NOT_FOUND, "Method not found: $method")
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission denied: ${e.message}")
            UWBProtocol.createErrorResponse(id, UWBProtocol.ErrorCode.PERMISSION_DENIED, e.message ?: "Permission denied")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid argument: ${e.message}")
            UWBProtocol.createErrorResponse(id, UWBProtocol.ErrorCode.INVALID_PARAMS, e.message ?: "Invalid parameters")
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Illegal state: ${e.message}")
            UWBProtocol.createErrorResponse(id, UWBProtocol.ErrorCode.BRIDGE_ERROR, e.message ?: "Bridge error")
        } catch (e: Exception) {
            Log.e(TAG, "Error handling $method", e)
            UWBProtocol.createErrorResponse(id, UWBProtocol.ErrorCode.INTERNAL_ERROR, "Internal error: ${e.message}")
        } finally {
            val duration = System.currentTimeMillis() - startTime
            if (duration > 1000) Log.w(TAG, "Slow request: $method took ${duration}ms")
        }
    }

    // ---- Auth ----

    private fun handleAuthSession(params: JSONObject): JSONObject {
        val deviceToken = params.optString("deviceToken", "")
        val clientId = params.optString("clientId", "unknown")
        return authManager.createSessionToken(clientId, deviceToken)
    }

    private fun handleAuthRefresh(params: JSONObject): JSONObject {
        val sessionToken = params.optString("sessionToken", "")
        return authManager.refreshSessionToken(sessionToken)
            ?: UWBProtocol.createErrorResponse("", UWBProtocol.ErrorCode.UNAUTHORIZED, "Invalid or expired session token")
    }

    private fun handleAuthRevoke(params: JSONObject): JSONObject {
        val revoked = authManager.revokeSessionToken(params.optString("sessionToken", ""))
        return JSONObject().put("revoked", revoked)
    }

    // ---- Bridge info ----

    private fun handleBridgeInfo(): JSONObject {
        return JSONObject().apply {
            put("protocolVersion", UWBProtocol.VERSION)
            put("bridgeVersion", UWBProtocol.BRIDGE_VERSION)
            put("platform", "android")
            put("workspaceRoot", fileOperations.getWorkspacePath())
            put("workspaceLabel", fileOperations.getWorkspaceLabel())
            put("capabilities", JSONObject().apply {
                put(UWBProtocol.Capability.FS, true)
                put(UWBProtocol.Capability.WATCH, true)
                put(UWBProtocol.Capability.STREAM, true)
                put(UWBProtocol.Capability.BATCH, true)
                put(UWBProtocol.Capability.SEARCH, true)
                put(UWBProtocol.Capability.METADATA, true)
            })
            put("limits", JSONObject().apply {
                put("maxFileSize", UWBProtocol.Limits.MAX_FILE_SIZE)
                put("maxBatchOps", UWBProtocol.Limits.MAX_BATCH_OPS)
                put("maxWatchers", UWBProtocol.Limits.MAX_WATCHERS)
                put("maxConcurrentStreams", UWBProtocol.Limits.MAX_CONCURRENT_STREAMS)
            })
            put("permissions", JSONObject().apply {
                put(UWBProtocol.Permission.FS_EDIT, "allow")
                put(UWBProtocol.Permission.DESTRUCTIVE, "ask")
                put(UWBProtocol.Permission.OUTSIDE, "deny")
            })
        }
    }

    // ---- Watch ----

    private fun handleWatchChanges(conn: UWBWebSocketServer.WSConnection, params: JSONObject): JSONObject {
        val path = params.optString("path", ".")
        val events = params.optJSONArray("events")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.toSet()
        } ?: setOf(
            UWBProtocol.WatchEvent.CREATE,
            UWBProtocol.WatchEvent.MODIFY,
            UWBProtocol.WatchEvent.DELETE,
            UWBProtocol.WatchEvent.RENAME
        )

        val watcherId = "watch_${watcherIdCounter.incrementAndGet()}"
        val watcher = Watcher(watcherId, path, events, conn)
        synchronized(watchers) {
            if (watchers.size >= maxWatchers) {
                throw IllegalStateException("Watcher limit reached ($maxWatchers); stop an unused watcher and retry")
            }
            watchers[watcherId] = watcher
        }
        try {
            startWatcher(watcher)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            watchers.remove(watcherId)
            watcher.stop()
            throw IllegalStateException("Watcher capacity is busy; stop an unused watcher and retry")
        }
        return JSONObject().put("watcherId", watcherId).put("path", path)
    }

    private fun handleUnwatch(params: JSONObject): JSONObject {
        val watcher = watchers.remove(params.optString("watcherId", ""))
        watcher?.stop()
        return JSONObject().put("stopped", watcher != null)
    }

    private fun startWatcher(watcher: Watcher) {
        executor.execute {
            var lastState = getDirectoryState(watcher.path)
            while (watchers.containsKey(watcher.id) && !watcher.stopped) {
                try {
                    Thread.sleep(2000)
                } catch (_: InterruptedException) {
                    break
                }
                if (watcher.stopped) break
                val currentState = getDirectoryState(watcher.path)
                detectChanges(watcher, lastState, currentState)
                lastState = currentState
            }
        }
    }

    private fun getDirectoryState(path: String): Map<String, FileState> {
        val result = mutableMapOf<String, FileState>()
        try {
            val dir: DocumentFile = fileOperations.resolvePath(path)
            if (dir.isDirectory) {
                fun walk(folder: DocumentFile, prefix: String) {
                    folder.listFiles()?.forEach { child ->
                        val name = child.name ?: return@forEach
                        val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                        result[rel] = FileState(rel, child.isDirectory, child.length(), child.lastModified())
                        if (child.isDirectory) walk(child, rel)
                    }
                }
                walk(dir, "")
            }
        } catch (_: Exception) {
            // Ignore transient SAF errors
        }
        return result
    }

    private fun detectChanges(watcher: Watcher, old: Map<String, FileState>, new: Map<String, FileState>) {
        for ((path, nf) in new) {
            val of = old[path]
            when {
                of == null && UWBProtocol.WatchEvent.CREATE in watcher.events ->
                    sendEvent(watcher, UWBProtocol.WatchEvent.CREATE, path)
                of != null && (of.mtime != nf.mtime || of.size != nf.size) &&
                    UWBProtocol.WatchEvent.MODIFY in watcher.events ->
                    sendEvent(watcher, UWBProtocol.WatchEvent.MODIFY, path)
            }
        }
        for ((path) in old) {
            if (!new.containsKey(path) && UWBProtocol.WatchEvent.DELETE in watcher.events) {
                sendEvent(watcher, UWBProtocol.WatchEvent.DELETE, path)
            }
        }
    }

    private fun sendEvent(watcher: Watcher, event: String, path: String) {
        val notification = UWBProtocol.createNotification(UWBProtocol.Method.FILE_CHANGED, JSONObject().apply {
            put("watcherId", watcher.id)
            put("event", event)
            put("path", path)
            put("timestamp", System.currentTimeMillis())
        })
        server?.sendJson(watcher.connection, notification)
    }

    // ---- Batch ----

    private fun handleBatchOperations(params: JSONObject): JSONObject {
        val operations = params.optJSONArray("operations") ?: JSONArray()
        val stopOnError = params.optBoolean("stopOnError", true)
        val results = JSONArray()
        var completed = 0
        var failed = 0

        for (i in 0 until operations.length()) {
            val op = operations.optJSONObject(i) ?: continue
            val method = op.optString("method", "")
            val opParams = op.optJSONObject("params") ?: JSONObject()
            requestCounter.incrementAndGet()
            try {
                val result = when (method) {
                    UWBProtocol.Method.CREATE_DIRECTORY -> fileOperations.createDirectory(opParams)
                    UWBProtocol.Method.WRITE_FILE -> fileOperations.writeFile(opParams)
                    UWBProtocol.Method.CREATE_FILE -> fileOperations.createFile(opParams)
                    UWBProtocol.Method.RENAME_FILE -> fileOperations.renameFile(opParams)
                    UWBProtocol.Method.DELETE_FILE -> fileOperations.deleteFile(opParams)
                    else -> throw IllegalArgumentException("Unsupported batch operation: $method")
                }
                results.put(JSONObject().put("success", true).put("result", result))
                completed++
            } catch (e: Exception) {
                results.put(JSONObject().put("success", false).put("error", e.message))
                failed++
                if (stopOnError) break
            }
        }
        return JSONObject().put("results", results).put("completed", completed).put("failed", failed)
    }

    private fun handlePing(params: JSONObject): JSONObject =
        JSONObject().put("t", params.optLong("t", 0L)).put("serverTime", System.currentTimeMillis())

    fun shutdown() {
        watchers.values.forEach { it.stop() }
        watchers.clear()
        executor.shutdownNow()
    }

    private data class FileState(
        val path: String,
        val isDir: Boolean,
        val size: Long,
        val mtime: Long
    )

    private class Watcher(
        val id: String,
        val path: String,
        val events: Set<String>,
        val connection: UWBWebSocketServer.WSConnection
    ) {
        @Volatile var stopped = false
        fun stop() { stopped = true }
    }
}
