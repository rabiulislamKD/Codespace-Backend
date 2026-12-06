package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.EOFException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Minimal, bounded Chrome DevTools Protocol transport for the bundled Node inspector. */
internal object AndroidNodeInspector {
    private const val MAX_FRAME = 2_000_000
    private data class Session(
        val id: String,
        val port: Int,
        val socket: Socket,
        val output: java.io.OutputStream,
        val pending: ConcurrentHashMap<Long, CompletableFuture<JSONObject>> = ConcurrentHashMap(),
        val events: LinkedBlockingQueue<JSONObject> = LinkedBlockingQueue(500),
        val sequence: AtomicLong = AtomicLong(1),
        @Volatile var closed: Boolean = false
    )
    private val sessions = ConcurrentHashMap<String, Session>()
    private val random = SecureRandom()

    fun targets(port: Int): JSONObject {
        require(port in 1024..65535) { "Invalid Node inspector port" }
        val conn = URL("http://127.0.0.1:$port/json/list").openConnection() as HttpURLConnection
        conn.connectTimeout = 1500; conn.readTimeout = 2500; conn.instanceFollowRedirects = false
        try {
            val code = conn.responseCode
            require(code in 200..299) { "Node inspector returned HTTP $code" }
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); var n: Int
                while (input.read(b).also { n = it } > 0) { require(out.size() + n <= 256_000) { "Inspector target response is too large" }; out.write(b, 0, n) }
                out.toByteArray()
            }
            val arr = JSONArray(String(bytes, StandardCharsets.UTF_8))
            return JSONObject().put("port", port).put("targets", arr)
        } finally { conn.disconnect() }
    }

    fun connect(idRaw: String, port: Int): JSONObject {
        val id = idRaw.trim()
        require(id.matches(Regex("^[A-Za-z0-9_-]{1,48}$"))) { "Invalid debugger session ID" }
        require(port in 1024..65535) { "Invalid Node inspector port" }
        disconnect(id)
        val targets = targets(port).optJSONArray("targets") ?: JSONArray()
        val target = (0 until targets.length()).mapNotNull { targets.optJSONObject(it) }
            .firstOrNull { it.optString("webSocketDebuggerUrl").isNotBlank() }
            ?: throw IllegalStateException("Node inspector has no debuggable target yet; wait for the process to start")
        val ws = URL(target.optString("webSocketDebuggerUrl"))
        require(ws.protocol == "ws" && ws.host == "127.0.0.1" && ws.port == port && ws.userInfo == null) { "Inspector returned an unexpected WebSocket endpoint" }
        val socket = Socket()
        socket.tcpNoDelay = true
        socket.connect(java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 2500)
        socket.soTimeout = 0
        val keyBytes = ByteArray(16).also { random.nextBytes(it) }
        val key = Base64.getEncoder().encodeToString(keyBytes)
        val path = (ws.path.ifBlank { "/" }) + (if (ws.query.isNullOrBlank()) "" else "?${ws.query}")
        val request = "GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nOrigin: http://127.0.0.1\r\n\r\n"
        socket.getOutputStream().write(request.toByteArray(StandardCharsets.US_ASCII)); socket.getOutputStream().flush()
        val response = readHttpHeaders(socket.getInputStream(), 16_384)
        require(response.startsWith("HTTP/1.1 101") || response.startsWith("HTTP/1.0 101")) { "Node inspector WebSocket handshake failed: ${response.lineSequence().firstOrNull()}" }
        val accept = response.lineSequence().firstOrNull { it.startsWith("Sec-WebSocket-Accept:", true) }?.substringAfter(':')?.trim()
        val expected = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(StandardCharsets.US_ASCII)))
        require(accept == expected) { "Node inspector WebSocket accept key did not match" }
        val session = Session(id, port, socket, socket.getOutputStream())
        sessions[id] = session
        Thread({ readLoop(session) }, "codespace-node-inspector-${id.take(8)}").apply { isDaemon = true; start() }
        val targetInfo = JSONObject().put("id", target.optString("id")).put("type", target.optString("type"))
            .put("title", target.optString("title")).put("url", target.optString("url"))
        return JSONObject().put("connected", true).put("id", id).put("port", port).put("target", targetInfo)
    }

    private fun readHttpHeaders(input: java.io.InputStream, max: Int): String {
        val out = java.io.ByteArrayOutputStream(); var match = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (out.size() < max) {
            val b = input.read(); if (b < 0) throw EOFException("Inspector closed during WebSocket handshake")
            out.write(b)
            if (b.toByte() == end[match]) match++ else match = if (b.toByte() == end[0]) 1 else 0
            if (match == end.size) return String(out.toByteArray(), StandardCharsets.US_ASCII)
        }
        throw IllegalStateException("Inspector handshake headers exceeded limit")
    }

    private fun readLoop(s: Session) {
        try {
            val input = DataInputStream(s.socket.getInputStream())
            while (!s.closed) {
                val first = input.readUnsignedByte(); val second = input.readUnsignedByte()
                val opcode = first and 0x0f; val masked = (second and 0x80) != 0
                var length = (second and 0x7f).toLong()
                if (length == 126L) length = input.readUnsignedShort().toLong()
                else if (length == 127L) length = input.readLong()
                require(length in 0..MAX_FRAME.toLong()) { "Inspector WebSocket frame exceeds 2 MB" }
                val mask = if (masked) ByteArray(4).also { input.readFully(it) } else null
                val payload = ByteArray(length.toInt()); input.readFully(payload)
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (opcode) {
                    0x1 -> {
                        val msg = JSONObject(String(payload, StandardCharsets.UTF_8))
                        if (msg.has("id")) {
                            val pending = s.pending.remove(msg.optLong("id"))
                            if (pending != null) pending.complete(msg) else s.events.offer(msg)
                        } else s.events.offer(msg)
                    }
                    0x8 -> break
                    0x9 -> writeFrame(s, 0xA, payload)
                    0xA -> Unit
                }
            }
        } catch (_: Exception) {
            // Close below completes pending requests with a consistent error.
        } finally {
            s.closed = true
            s.pending.values.forEach { it.completeExceptionally(IllegalStateException("Node inspector connection closed")) }
            s.pending.clear()
            runCatching { s.socket.close() }
            sessions.remove(s.id, s)
        }
    }

    private fun writeFrame(s: Session, opcode: Int, bytes: ByteArray) {
        require(bytes.size <= MAX_FRAME) { "Inspector message exceeds 2 MB" }
        synchronized(s.output) {
            val out = s.output
            out.write(0x80 or opcode)
            when {
                bytes.size < 126 -> out.write(0x80 or bytes.size)
                bytes.size <= 65535 -> { out.write(0x80 or 126); out.write((bytes.size shr 8) and 255); out.write(bytes.size and 255) }
                else -> { out.write(0x80 or 127); val len = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(bytes.size.toLong()).array(); out.write(len) }
            }
            val mask = ByteArray(4).also { random.nextBytes(it) }; out.write(mask)
            val masked = ByteArray(bytes.size) { i -> (bytes[i].toInt() xor mask[i % 4].toInt()).toByte() }
            out.write(masked); out.flush()
        }
    }

    fun request(id: String, method: String, params: JSONObject = JSONObject(), timeoutMs: Long = 10_000): JSONObject {
        val s = sessions[id] ?: throw IllegalArgumentException("Debugger session is not connected")
        require(method.matches(Regex("^[A-Za-z][A-Za-z0-9_.]{0,127}$"))) { "Invalid inspector method" }
        require(params.toString().toByteArray(StandardCharsets.UTF_8).size <= 256_000) { "Inspector parameters exceed 256 KB" }
        val requestId = s.sequence.getAndIncrement()
        val future = CompletableFuture<JSONObject>()
        s.pending[requestId] = future
        try {
            writeFrame(s, 0x1, JSONObject().put("id", requestId).put("method", method).put("params", params).toString().toByteArray(StandardCharsets.UTF_8))
            val response = future.get(timeoutMs.coerceIn(500, 30_000), TimeUnit.MILLISECONDS)
            if (response.has("error")) throw IllegalStateException("Inspector ${response.optJSONObject("error")?.optString("message", "request failed")}")
            return JSONObject().put("id", requestId).put("method", method).put("result", response.optJSONObject("result") ?: JSONObject())
        } catch (e: Exception) {
            s.pending.remove(requestId)
            throw e
        }
    }

    fun events(id: String, limit: Int = 100): JSONObject {
        val s = sessions[id] ?: throw IllegalArgumentException("Debugger session is not connected")
        val rows = JSONArray(); repeat(limit.coerceIn(1, 250)) { val item = s.events.poll() ?: return@repeat; rows.put(item) }
        return JSONObject().put("id", id).put("events", rows).put("count", rows.length())
    }

    fun disconnect(id: String): JSONObject {
        val s = sessions.remove(id) ?: return JSONObject().put("disconnected", false).put("id", id)
        s.closed = true; runCatching { writeFrame(s, 0x8, byteArrayOf()) }; runCatching { s.socket.close() }
        s.pending.values.forEach { it.completeExceptionally(IllegalStateException("Debugger disconnected")) }; s.pending.clear()
        return JSONObject().put("disconnected", true).put("id", id)
    }

    fun clear() { sessions.keys.toList().forEach { disconnect(it) } }
}
