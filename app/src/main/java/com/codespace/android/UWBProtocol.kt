package com.codespace.android

import org.json.JSONObject
import org.json.JSONArray

/**
 * Universal Workspace Protocol (UWP) constants and message types.
 * Shared between Android bridge service and remote connectors.
 */
object UWBProtocol {
    // Protocol version
    const val VERSION = "1.0"
    const val BRIDGE_VERSION = "3.19.0-uwb1"

    // JSON-RPC constants
    const val JSONRPC_VERSION = "2.0"

    // Standard JSON-RPC error codes
    object ErrorCode {
        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
        const val INTERNAL_ERROR = -32603

        // UWP-specific error codes
        const val PERMISSION_DENIED = -32000
        const val PATH_NOT_FOUND = -32001
        const val PATH_TRAVERSAL = -32002
        const val QUOTA_EXCEEDED = -32003
        const val CONFLICT = -32004
        const val OFFLINE = -32005
        const val BRIDGE_ERROR = -32006
        const val UNAUTHORIZED = -32007
        const val NOT_IMPLEMENTED = -32008
    }

    // Method names
    object Method {
        // Authentication
        const val AUTH_SESSION = "auth_session"
        const val AUTH_REFRESH = "auth_refresh"
        const val AUTH_REVOKE = "auth_revoke"

        // Bridge info
        const val BRIDGE_INFO = "bridge_info"

        // File operations
        const val LIST_FILES = "list_files"
        const val READ_FILE = "read_file"
        const val WRITE_FILE = "write_file"
        const val CREATE_FILE = "create_file"
        const val CREATE_DIRECTORY = "create_directory"
        const val RENAME_FILE = "rename_file"
        const val DELETE_FILE = "delete_file"
        const val SEARCH_FILES = "search_files"
        const val GET_FILE_METADATA = "get_file_metadata"

        // Watch/streaming
        const val WATCH_CHANGES = "watch_changes"
        const val UNWATCH = "unwatch"
        const val STREAM_FILE = "stream_file"

        // Batch
        const val BATCH_OPERATIONS = "batch_operations"

        // Ping/heartbeat
        const val PING = "ping"

        // Notifications (bridge → client)
        const val FILE_CHANGED = "file_changed"
        const val STREAM_START = "stream_start"
        const val STREAM_CHUNK = "stream_chunk"
        const val STREAM_END = "stream_end"
        const val OPERATION_QUEUED = "operation_queued"
        const val OPERATION_PROCESSED = "operation_processed"
    }

    // Event types for watch_changes
    object WatchEvent {
        const val CREATE = "create"
        const val MODIFY = "modify"
        const val DELETE = "delete"
        const val RENAME = "rename"
    }

    // Entry types for list_files
    object EntryType {
        const val FILE = "file"
        const val DIRECTORY = "directory"
        const val SYMLINK = "symlink"
    }

    // Encodings for read/write
    object Encoding {
        const val UTF8 = "utf-8"
        const val BASE64 = "base64"
        const val HEX = "hex"
    }

    // Default limits
    object Limits {
        const val MAX_FILE_SIZE = 100 * 1024 * 1024L // 100MB
        const val MAX_BATCH_OPS = 100
        const val MAX_WATCHERS = 10
        const val MAX_CONCURRENT_STREAMS = 3
        const val DEFAULT_CHUNK_SIZE = 64 * 1024 // 64KB
        const val MAX_QUEUED_OPERATIONS = 1000
        const val MAX_QUEUED_BYTES = 50 * 1024 * 1024L // 50MB
        const val SESSION_TTL_MS = 60 * 60 * 1000L // 1 hour
        const val DEVICE_TOKEN_TTL_DAYS = 30
        const val HEARTBEAT_INTERVAL_MS = 30 * 1000 // 30s
        const val RECONNECT_BASE_DELAY_MS = 1000
        const val RECONNECT_MAX_DELAY_MS = 60 * 1000
    }

    // Permission names (matching agent-server.js)
    object Permission {
        const val FS_EDIT = "fsEdit"
        const val DESTRUCTIVE = "destructive"
        const val OUTSIDE = "outside"
        const val TERMINAL = "terminal"
        const val NETWORK = "network"
        const val BROWSER = "browser"
        const val EXT = "ext"
        const val NATIVE_CODE = "nativeCode"
        const val MCP = "mcp"
        const val GIT = "git"
        const val SANDBOX_CREATE = "sandboxCreate"
        const val SANDBOX_EXEC = "sandboxExec"
        const val SANDBOX_NETWORK = "sandboxNetwork"
        const val SANDBOX_MOUNT = "sandboxMount"
        const val SANDBOX_EXPORT = "sandboxExport"
        const val SANDBOX_DESTROY = "sandboxDestroy"
        const val SANDBOX_PROFILES = "sandboxProfiles"
    }

    // Capability flags
    object Capability {
        const val FS = "fs"
        const val WATCH = "watch"
        const val STREAM = "stream"
        const val BATCH = "batch"
        const val SEARCH = "search"
        const val METADATA = "metadata"
    }

    // WebSocket subprotocol
    const val WS_SUBPROTOCOL = "uwb-v1"

    // HTTP endpoint paths
    object HttpPath {
        const val BASE = "/uws"
        const val RPC = "/uws/http/rpc"
        const val STREAM = "/uws/http/stream"
        const val WATCH = "/uws/http/watch"
        const val AUTH_SESSION = "/uws/http/auth/session"
        const val AUTH_REFRESH = "/uws/http/auth/refresh"
        const val INFO = "/uws/http/info"
    }

    // Query parameter names
    object QueryParam {
        const val TOKEN = "token"
        const val CLIENT_ID = "clientId"
        const val PROTOCOL_VERSION = "v"
    }

    // Header names
    object Header {
        const val AUTHORIZATION = "Authorization"
        const val CONTENT_TYPE = "Content-Type"
        const val CLIENT_ID = "X-Client-ID"
        const val PROTOCOL_VERSION = "X-UWB-Version"
    }

    /**
     * Create a JSON-RPC request object
     */
    fun createRequest(id: String, method: String, params: JSONObject = JSONObject()): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", JSONRPC_VERSION)
            put("id", id)
            put("method", method)
            put("params", params)
        }
    }

    /**
     * Create a JSON-RPC success response
     */
    fun createResponse(id: String, result: Any): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", JSONRPC_VERSION)
            put("id", id)
            put("result", result)
        }
    }

    /**
     * Create a JSON-RPC error response
     */
    fun createErrorResponse(id: String?, code: Int, message: String, data: JSONObject? = null): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", JSONRPC_VERSION)
            put("id", id ?: JSONObject.NULL)
            put("error", JSONObject().apply {
                put("code", code)
                put("message", message)
                if (data != null) put("data", data)
            })
        }
    }

    /**
     * Create a JSON-RPC notification (no id)
     */
    fun createNotification(method: String, params: JSONObject = JSONObject()): JSONObject {
        return JSONObject().apply {
            put("jsonrpc", JSONRPC_VERSION)
            put("method", method)
            put("params", params)
        }
    }

    /**
     * Create a standard error data object
     */
    fun createErrorData(code: String, details: JSONObject = JSONObject()): JSONObject {
        return JSONObject().put("code", code).put("details", details)
    }

    /**
     * Validate that a path is safe (no traversal, within workspace)
     */
    fun isSafePath(path: String, workspaceRoot: String): Boolean {
        if (path.isBlank()) return false
        // Normalize path
        val normalized = path.replace('\\', '/')
        // Check for traversal attempts
        if (normalized.contains("..") || normalized.startsWith("/")) return false
        // Additional checks for Windows reserved names, etc.
        val parts = normalized.split('/')
        for (part in parts) {
            if (part.isBlank() || part == "." || part == "..") return false
            // Windows reserved names
            if (part.matches(Regex("^(?i:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?$"))) return false
        }
        return true
    }

    /**
     * Normalize a path (remove redundant separators, resolve .)
     */
    fun normalizePath(path: String): String {
        var result = path.replace('\\', '/')
        // Remove duplicate slashes
        while (result.contains("//")) result = result.replace("//", "/")
        // Remove leading ./
        if (result.startsWith("./")) result = result.substring(2)
        // Remove trailing slash unless it's just "/"
        if (result.length > 1 && result.endsWith("/")) result = result.dropLast(1)
        return result
    }

    /**
     * Get file entry type from DocumentFile
     */
    fun getEntryType(doc: androidx.documentfile.provider.DocumentFile): String {
        return when {
            doc.isDirectory -> EntryType.DIRECTORY
            doc.isFile -> EntryType.FILE
            else -> EntryType.FILE // Default
        }
    }

    /**
     * Get file mode string from DocumentFile
     */
    fun getFileMode(doc: androidx.documentfile.provider.DocumentFile): String {
        return when {
            doc.isDirectory -> "0755"
            doc.isFile -> "0644"
            else -> "0644"
        }
    }
}