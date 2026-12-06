package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Loopback-only, stateless Streamable HTTP MCP endpoint used by the per-run OpenCode CLI server.
 * Every tool call is forwarded to CodeSpace's WebView tool registry; no tool implementation or
 * permission policy is duplicated here.
 */
internal object AndroidOpenCodeMcpGateway {
    data class Config(val port: Int, val token: String, val url: String)

    private const val MAX_HEADER = 16 * 1024
    private const val MAX_BODY = 1024 * 1024
    const val TOOL_TIMEOUT_MS = 610_000L
    // The gateway implements the initialize/notifications legacy handshake. The OpenCode
    // config explicitly selects protocol=legacy, so never advertise the stateless 2026 revision.
    private val supportedProtocolVersions = setOf("2025-11-25", "2025-06-18", "2025-03-26")
    private val random = SecureRandom()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var config: Config? = null
    @Volatile private var handler: ((JSONObject) -> JSONObject)? = null
    private val running = AtomicBoolean(false)
    // Bound queued sockets as well as active workers; unauthenticated local clients must not be
    // able to enqueue an unlimited number of waiting requests.
    private val workers = ThreadPoolExecutor(
        4, 8, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(32),
        java.util.concurrent.ThreadFactory { r -> Thread(r, "codespace-opencode-mcp").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    @Synchronized fun start(dispatch: (JSONObject) -> JSONObject): Config {
        handler = dispatch
        config?.let { if (running.get() && server?.isClosed == false) return it }
        val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        socket.soTimeout = 0
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        val next = Config(socket.localPort, token, "http://127.0.0.1:${socket.localPort}/mcp")
        server = socket
        config = next
        running.set(true)
        Thread({ acceptLoop(socket) }, "codespace-opencode-mcp-listener").apply {
            isDaemon = true
            start()
        }
        return next
    }

    @Synchronized fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
        config = null
        handler = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get() && !socket.isClosed) {
            try {
                val client = socket.accept()
                try {
                    workers.execute { handle(client) }
                } catch (_: RejectedExecutionException) {
                    // The bounded worker queue is full; close instead of retaining the socket.
                    runCatching { client.close() }
                }
            } catch (_: Exception) {
                if (!running.get() || socket.isClosed) break
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            // Requests should arrive immediately; long tool execution happens after the body is read.
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val output = BufferedOutputStream(client.getOutputStream())
            try {
                val headerBytes = readHeaders(input)
                val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
                val lines = headerText.split("\r\n")
                val request = lines.firstOrNull().orEmpty().trim().split(Regex("\\s+"))
                if (request.size != 3 || !request[2].startsWith("HTTP/1.")) {
                    respond(output, 400, "application/json", errorBody("Malformed HTTP request"))
                    return
                }
                val method = request[0].uppercase()
                val path = request[1].substringBefore('?')
                if (path != "/mcp") {
                    respond(output, 404, "application/json", errorBody("Not found"))
                    return
                }

                val headers = LinkedHashMap<String, String>()
                for (line in lines.drop(1)) {
                    if (line.isEmpty()) continue
                    if (line.firstOrNull()?.isWhitespace() == true) {
                        respond(output, 400, "application/json", errorBody("Folded HTTP headers are not supported"))
                        return
                    }
                    val at = line.indexOf(':')
                    if (at <= 0) {
                        respond(output, 400, "application/json", errorBody("Malformed HTTP header"))
                        return
                    }
                    val name = line.substring(0, at).trim().lowercase()
                    val value = line.substring(at + 1).trim()
                    if (name in setOf("authorization", "content-length", "content-type", "origin", "transfer-encoding", "host") && headers.containsKey(name)) {
                        respond(output, 400, "application/json", errorBody("Duplicate $name header"))
                        return
                    }
                    headers[name] = if (headers.containsKey(name)) headers.getValue(name) + ", " + value else value
                }

                // MCP's local-server security guidance requires Origin validation as well as loopback binding.
                if (!isAllowedOrigin(headers["origin"])) {
                    respond(output, 403, "application/json", errorBody("Origin is not allowed"))
                    return
                }

                val expected = config?.token.orEmpty()
                if (expected.isBlank() || !validBearer(headers["authorization"].orEmpty(), expected)) {
                    respond(output, 401, "application/json", errorBody("Unauthorized"))
                    return
                }

                if (method != "POST") {
                    // This server is stateless and never initiates server-to-client messages.
                    // 405 is the Streamable HTTP signal that no standalone GET SSE stream is offered.
                    respond(output, 405, "application/json", errorBody("Only POST is supported"), mapOf("Allow" to "POST"))
                    return
                }

                val contentType = headers["content-type"].orEmpty().substringBefore(';').trim().lowercase()
                if (contentType != "application/json") {
                    respond(output, 415, "application/json", errorBody("Content-Type must be application/json"))
                    return
                }
                val accept = headers["accept"]?.lowercase().orEmpty()
                if (accept.isNotBlank() && !accept.contains("application/json") && !accept.contains("*/*")) {
                    respond(output, 406, "application/json", errorBody("This endpoint returns application/json"))
                    return
                }
                val protocolHeader = headers["mcp-protocol-version"]
                if (protocolHeader != null && protocolHeader !in supportedProtocolVersions) {
                    respond(output, 400, "application/json", errorBody("Unsupported MCP-Protocol-Version"))
                    return
                }
                val body = readBody(input, headers)
                if (body.isEmpty()) {
                    respond(output, 400, "application/json", errorBody("MCP request body is empty"))
                    return
                }
                val rpc = try {
                    JSONObject(String(body, StandardCharsets.UTF_8))
                } catch (_: Exception) {
                    respond(output, 400, "application/json", errorBody("MCP request body is not valid JSON"))
                    return
                }
                if (rpc.optString("jsonrpc", "") != "2.0") {
                    respond(output, 400, "application/json", errorBody("jsonrpc must be 2.0"))
                    return
                }

                val methodName = rpc.optString("method", "")
                val hasId = rpc.has("id") && rpc.opt("id") != JSONObject.NULL
                val id = if (hasId) rpc.opt("id") else JSONObject.NULL
                if (methodName.isBlank()) {
                    // A server-to-client JSON-RPC response is valid on this endpoint even though
                    // this CodeSpace server does not currently initiate such requests.
                    if (!hasId && (rpc.has("result") || rpc.has("error"))) {
                        respond(output, 202, "application/json", "")
                    } else {
                        respond(output, 400, "application/json", errorBody("JSON-RPC method is required"))
                    }
                    return
                }
                if (!hasId) {
                    if (!methodName.startsWith("notifications/")) {
                        respond(output, 400, "application/json", errorBody("JSON-RPC requests require an id"))
                        return
                    }
                    if (methodName == "notifications/cancelled") {
                        val params = rpc.optJSONObject("params") ?: JSONObject()
                        val requestId = params.opt("requestId")
                        if (requestId != null && requestId != JSONObject.NULL) {
                            runCatching {
                                (handler ?: throw IllegalStateException("CodeSpace MCP tool host is unavailable"))(
                                    JSONObject().put("action", "cancel").put("requestId", requestId.toString())
                                )
                            }
                        }
                    }
                    // notifications/initialized and notifications/cancelled have no JSON-RPC response.
                    respond(output, 202, "application/json", "")
                    return
                }

                val result = when (methodName) {
                    "initialize" -> {
                        val params = rpc.optJSONObject("params") ?: JSONObject()
                        val requestedVersion = params.optString("protocolVersion", "2025-03-26")
                        val selectedVersion = if (requestedVersion in supportedProtocolVersions) requestedVersion else "2025-11-25"
                        JSONObject()
                            .put("protocolVersion", selectedVersion)
                            .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                            .put("serverInfo", JSONObject().put("name", "codespace-android").put("version", "1.1.0"))
                            .put("instructions", "Use CodeSpace tools for the currently opened workspace. Respect CodeSpace approval prompts. A denied operation must not be retried or bypassed. Tool availability depends on the active Android workspace, connected integrations, installed runtimes, and device capabilities.")
                    }
                    "ping" -> JSONObject()
                    "tools/list" -> {
                        val listed = (handler ?: throw IllegalStateException("CodeSpace MCP tool host is unavailable"))(
                            JSONObject().put("action", "list")
                        )
                        if (listed.has("error")) throw IllegalStateException(listed.optString("error"))
                        listed
                    }
                    "tools/call" -> {
                        val params = rpc.optJSONObject("params") ?: JSONObject()
                        val name = params.optString("name", "")
                        if (name.isBlank()) {
                            respond(output, 200, "application/json", rpcError(id, -32602, "tools/call requires a tool name").toString())
                            return
                        }
                        val called = (handler ?: throw IllegalStateException("CodeSpace MCP tool host is unavailable"))(
                            JSONObject()
                                .put("action", "call")
                                .put("requestId", id.toString())
                                .put("name", name)
                                .put("arguments", params.optJSONObject("arguments") ?: JSONObject())
                        )
                        val text = called.optString("text", called.optString("error", "Tool completed without text output"))
                        JSONObject()
                            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
                            .put("isError", called.has("error") || called.optBoolean("isError", false))
                    }
                    "resources/list" -> JSONObject().put("resources", JSONArray())
                    "resources/templates/list" -> JSONObject().put("resourceTemplates", JSONArray())
                    "prompts/list" -> JSONObject().put("prompts", JSONArray())
                    else -> {
                        respond(output, 200, "application/json", rpcError(id, -32601, "Method not found: $methodName").toString())
                        return
                    }
                }
                val payload = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
                respond(output, 200, "application/json", payload.toString())
            } catch (e: Exception) {
                runCatching {
                    respond(output, 400, "application/json", errorBody((e.message ?: "Bad request").take(500)))
                }
            }
        }
    }

    private fun isAllowedOrigin(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true // CLI clients normally do not send Origin.
        return try {
            val uri = URI(raw)
            uri.scheme.equals("http", ignoreCase = true) &&
                uri.host?.lowercase() in setOf("127.0.0.1", "localhost") &&
                uri.userInfo == null && uri.rawPath.isNullOrEmpty() &&
                uri.rawQuery == null && uri.rawFragment == null
        } catch (_: Exception) {
            false
        }
    }

    private fun validBearer(header: String, expected: String): Boolean {
        val split = header.indexOf(' ')
        if (split <= 0 || !header.substring(0, split).equals("Bearer", ignoreCase = true)) return false
        val supplied = header.substring(split + 1).trim()
        return supplied.isNotBlank() && constantTimeEquals(supplied, expected)
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var state = 0
        while (out.size() < MAX_HEADER) {
            val b = input.read()
            if (b < 0) throw IllegalStateException("Incomplete HTTP headers")
            out.write(b)
            state = when {
                state == 0 && b == 13 -> 1
                state == 1 && b == 10 -> 2
                state == 2 && b == 13 -> 3
                state == 3 && b == 10 -> 4
                b == 13 -> 1
                else -> 0
            }
            if (state == 4) return out.toByteArray()
        }
        throw IllegalStateException("MCP HTTP headers are too large")
    }

    private fun readBody(input: BufferedInputStream, headers: Map<String, String>): ByteArray {
        val transferEncoding = headers["transfer-encoding"]?.trim()?.lowercase()
        val contentLength = headers["content-length"]
        if (transferEncoding != null) {
            if (contentLength != null || transferEncoding != "chunked") {
                throw IllegalArgumentException("Invalid Transfer-Encoding / Content-Length combination")
            }
            return readChunkedBody(input)
        }
        val length = contentLength?.toIntOrNull()
            ?: throw IllegalArgumentException("Content-Length or chunked Transfer-Encoding is required")
        if (length <= 0 || length > MAX_BODY) throw IllegalArgumentException("MCP request body size is invalid")
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(body, offset, length - offset)
            if (count < 0) throw IllegalStateException("Incomplete MCP request body")
            offset += count
        }
        return body
    }

    private fun readChunkedBody(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var trailerBytes = 0
        while (true) {
            val line = readAsciiLine(input, 1024)
            val sizeText = line.substringBefore(';').trim()
            val size = sizeText.toLongOrNull(16)
                ?: throw IllegalArgumentException("Invalid HTTP chunk size")
            if (size < 0 || size > MAX_BODY || out.size().toLong() + size > MAX_BODY) {
                throw IllegalArgumentException("MCP request body is too large")
            }
            if (size == 0L) {
                while (true) {
                    val trailer = readAsciiLine(input, MAX_HEADER)
                    trailerBytes += trailer.length + 2
                    if (trailerBytes > MAX_HEADER) throw IllegalArgumentException("HTTP trailers are too large")
                    if (trailer.isEmpty()) break
                    if (!trailer.contains(':')) throw IllegalArgumentException("Malformed HTTP trailer")
                }
                break
            }
            var remaining = size.toInt()
            val chunk = ByteArray(minOf(8192, remaining))
            while (remaining > 0) {
                val count = input.read(chunk, 0, minOf(chunk.size, remaining))
                if (count < 0) throw IllegalStateException("Incomplete HTTP chunk")
                out.write(chunk, 0, count)
                remaining -= count
            }
            val cr = input.read(); val lf = input.read()
            if (cr != 13 || lf != 10) throw IllegalArgumentException("Malformed HTTP chunk terminator")
        }
        return out.toByteArray()
    }

    private fun readAsciiLine(input: BufferedInputStream, max: Int): String {
        val out = ByteArrayOutputStream()
        var previous = -1
        while (out.size() <= max) {
            val value = input.read()
            if (value < 0) throw IllegalStateException("Unexpected end of chunked HTTP body")
            if (previous == 13 && value == 10) {
                val bytes = out.toByteArray()
                return String(bytes, 0, (bytes.size - 1).coerceAtLeast(0), StandardCharsets.US_ASCII)
            }
            out.write(value)
            previous = value
        }
        throw IllegalArgumentException("HTTP chunk line is too long")
    }

    private fun rpcError(id: Any?, code: Int, message: String): JSONObject = JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", id ?: JSONObject.NULL)
        .put("error", JSONObject().put("code", code).put("message", message))

    private fun errorBody(message: String): String = JSONObject().put("error", message).toString()

    private fun respond(
        out: BufferedOutputStream,
        status: Int,
        type: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val label = when (status) {
            200 -> "OK"
            202 -> "Accepted"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            406 -> "Not Acceptable"
            411 -> "Length Required"
            413 -> "Payload Too Large"
            415 -> "Unsupported Media Type"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $label\r\n")
            append("Content-Type: $type; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            extraHeaders.forEach { (name, value) -> append("$name: $value\r\n") }
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))
}
