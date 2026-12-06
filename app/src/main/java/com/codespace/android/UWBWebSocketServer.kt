package com.codespace.android

import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight WebSocket server for UWB Bridge.
 * Runs on a background thread, handles multiple client connections,
 * and speaks JSON-RPC 2.0 text frames.
 */
class UWBWebSocketServer(
    private val host: String = "0.0.0.0",
    private val port: Int = 8080,
    private val messageHandler: UWBMessageHandler
) {

    private val TAG = "UWBWebSocketServer"
    private val selector: Selector = Selector.open()
    private val serverChannel: ServerSocketChannel = ServerSocketChannel.open().apply { configureBlocking(false) }
    private val workerThread = Thread(this::runSelector, "UWB-WS-Server").apply { isDaemon = true }
    private val running = AtomicBoolean(false)
    private val connections = ConcurrentHashMap<SocketChannel, WSConnection>()
    private val connectionIdCounter = AtomicLong(0)

    fun start() {
        if (running.getAndSet(true)) return
        try {
            serverChannel.socket().bind(InetSocketAddress(host, port))
            serverChannel.register(selector, SelectionKey.OP_ACCEPT)
            workerThread.start()
            Log.i(TAG, "UWB WebSocket server started on $host:$port")
        } catch (e: IOException) {
            running.set(false)
            Log.e(TAG, "Failed to start UWB WebSocket server on $host:$port", e)
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        selector.wakeup()
        try { workerThread.join(2000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        connections.values.forEach { it.close() }
        connections.clear()
        runCatching { serverChannel.close() }
        runCatching { selector.close() }
        Log.i(TAG, "UWB WebSocket server stopped")
    }

    fun isRunning(): Boolean = running.get()

    private fun runSelector() {
        while (running.get()) {
            try {
                if (selector.select(1000) == 0) continue
                val keys = selector.selectedKeys().iterator()
                while (keys.hasNext()) {
                    val key = keys.next()
                    keys.remove()
                    if (!key.isValid) continue
                    try {
                        when {
                            key.isAcceptable -> accept(key)
                            key.isReadable -> read(key)
                            key.isWritable -> write(key)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Selector key error", e)
                        (key.channel() as? SocketChannel)?.let { closeConnection(it) }
                    }
                }
            } catch (e: IOException) {
                if (running.get()) Log.e(TAG, "Selector loop error", e)
            } catch (e: Exception) {
                if (running.get()) Log.w(TAG, "Selector loop error", e)
            }
        }
    }

    private fun accept(key: SelectionKey) {
        val client = (key.channel() as ServerSocketChannel).accept() ?: return
        client.configureBlocking(false)
        client.register(selector, SelectionKey.OP_READ)
        connections[client] = WSConnection(client, connectionIdCounter.incrementAndGet())
        Log.d(TAG, "New connection: ${client.remoteAddress}")
    }

    private fun read(key: SelectionKey) {
        val channel = key.channel() as SocketChannel
        val conn = connections[channel] ?: return
        val buffer = ByteBuffer.allocate(8192)
        val bytesRead = try { channel.read(buffer) } catch (_: IOException) { -1 }
        if (bytesRead > 0) {
            buffer.flip()
            conn.receiveBuffer.put(buffer)
            processReceivedData(conn)
        } else if (bytesRead < 0) {
            closeConnection(channel)
        }
    }

    private fun processReceivedData(conn: WSConnection) {
        if (!conn.handshakeComplete) {
            val data = conn.receiveBuffer.array().copyOfRange(0, conn.receiveBuffer.position())
            val request = String(data, StandardCharsets.UTF_8)
            if (!request.contains("\r\n\r\n")) return
            handleHandshake(conn, request)
            return
        }

        conn.receiveBuffer.flip()
        try {
            while (true) {
                val frame = parseFrame(conn.receiveBuffer) ?: break
                when (frame.opcode) {
                    OPCODE_TEXT -> handleTextFrame(conn, frame.payload)
                    OPCODE_BINARY -> Log.d(TAG, "Binary frame: ${frame.payload.size} bytes")
                    OPCODE_PING -> sendFrame(conn, OPCODE_PONG, frame.payload)
                    OPCODE_PONG -> Unit
                    OPCODE_CLOSE -> { closeConnection(conn.channel); return }
                    else -> Unit
                }
            }
        } finally {
            conn.receiveBuffer.compact()
        }
    }

    private fun handleHandshake(conn: WSConnection, request: String) {
        val lines = request.lineSequence().toList()
        val requestLine = lines.firstOrNull() ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return

        val uri = Uri.parse("http://localhost${parts[1]}")
        val token = uri.getQueryParameter(UWBProtocol.QueryParam.TOKEN) ?: ""
        val clientId = uri.getQueryParameter(UWBProtocol.QueryParam.CLIENT_ID) ?: "unknown"

        if (messageHandler.authManager.validateSessionToken(token) == null) {
            sendHttpError(conn.channel, 401, "Invalid or expired session token")
            closeConnection(conn.channel)
            return
        }

        val wsKey = lines.firstOrNull { it.startsWith("Sec-WebSocket-Key:", ignoreCase = true) }
            ?.substringAfter(":")?.trim()
        if (wsKey == null) {
            sendHttpError(conn.channel, 400, "Missing Sec-WebSocket-Key")
            closeConnection(conn.channel)
            return
        }

        val response = String.format(HTTP_UPGRADE_RESPONSE, computeAcceptKey(wsKey))
        writeFully(conn.channel, response.toByteArray(StandardCharsets.UTF_8))

        conn.handshakeComplete = true
        conn.clientId = clientId
        conn.receiveBuffer.clear()

        sendJson(conn, UWBProtocol.createNotification("connected", JSONObject().apply {
            put("clientId", clientId)
            put("protocolVersion", UWBProtocol.VERSION)
        }))
    }

    private fun handleTextFrame(conn: WSConnection, payload: ByteArray) {
        try {
            val request = JSONObject(String(payload, StandardCharsets.UTF_8))
            val id = request.optString("id", "")
            val method = request.optString("method", "")
            val params = request.optJSONObject("params") ?: JSONObject()

            try {
                requestExecutor.execute {
                    try {
                        sendJson(conn, messageHandler.handleRequest(conn, method, params, id))
                    } catch (e: Exception) {
                        sendJson(conn, UWBProtocol.createErrorResponse(
                            id, UWBProtocol.ErrorCode.INTERNAL_ERROR, e.message ?: "Internal error"
                        ))
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                sendJson(conn, UWBProtocol.createErrorResponse(
                    id, UWBProtocol.ErrorCode.BRIDGE_ERROR, "Bridge is busy; retry this request"
                ))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Invalid JSON-RPC request", e)
        }
    }

    /** Public so the message handler can push watch notifications. */
    fun sendJson(conn: WSConnection, json: JSONObject) {
        sendFrame(conn, OPCODE_TEXT, json.toString().toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendFrame(conn: WSConnection, opcode: Int, payload: ByteArray) {
        val header = when {
            payload.size < 126 -> byteArrayOf((0x80 or opcode).toByte(), payload.size.toByte())
            payload.size < 65536 -> byteArrayOf(
                (0x80 or opcode).toByte(), 126.toByte(),
                (payload.size ushr 8).toByte(), payload.size.toByte()
            )
            else -> {
                val b = ByteBuffer.allocate(10)
                b.put((0x80 or opcode).toByte()); b.put(127.toByte()); b.putLong(payload.size.toLong())
                b.array()
            }
        }
        val frame = ByteBuffer.allocate(header.size + payload.size).put(header).put(payload).array()
        conn.writeQueue.add(ByteBuffer.wrap(frame))
        conn.channel.keyFor(selector)?.interestOps(SelectionKey.OP_READ or SelectionKey.OP_WRITE)
        selector.wakeup()
    }

    private fun write(key: SelectionKey) {
        val conn = connections[key.channel() as SocketChannel] ?: return
        while (true) {
            val buffer = conn.writeQueue.peek() ?: break
            try {
                conn.channel.write(buffer)
            } catch (_: IOException) {
                closeConnection(conn.channel)
                return
            }
            if (buffer.hasRemaining()) break
            conn.writeQueue.poll()
        }
        if (conn.writeQueue.isEmpty()) key.interestOps(SelectionKey.OP_READ)
    }

    private fun closeConnection(channel: SocketChannel) {
        val conn = connections.remove(channel) ?: return
        conn.close()
        Log.d(TAG, "Connection closed: ${conn.clientId}")
    }

    private fun writeFully(channel: SocketChannel, bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) {
            try { channel.write(buffer) } catch (_: IOException) { break }
        }
    }

    private fun sendHttpError(channel: SocketChannel, code: Int, message: String) {
        val response = "HTTP/1.1 $code $message\r\nContent-Type: text/plain\r\nContent-Length: ${message.length}\r\n\r\n$message"
        writeFully(channel, response.toByteArray(StandardCharsets.UTF_8))
    }

    private fun computeAcceptKey(key: String): String {
        val sha1 = MessageDigest.getInstance("SHA-1")
        sha1.update((key + WS_GUID).toByteArray(StandardCharsets.UTF_8))
        return android.util.Base64.encodeToString(sha1.digest(), android.util.Base64.NO_WRAP)
    }

    private fun parseFrame(buffer: ByteBuffer): WSFrame? {
        if (buffer.remaining() < 2) return null
        buffer.mark()
        val b1 = buffer.get().toInt() and 0xFF
        val b2 = buffer.get().toInt() and 0xFF
        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = b2 and 0x7F

        if (length == 126) {
            if (buffer.remaining() < 2) { buffer.reset(); return null }
            length = buffer.short.toInt() and 0xFFFF
        } else if (length == 127) {
            if (buffer.remaining() < 8) { buffer.reset(); return null }
            length = buffer.long.toInt()
        }

        var mask: ByteArray? = null
        if (masked) {
            if (buffer.remaining() < 4) { buffer.reset(); return null }
            mask = ByteArray(4).also { buffer.get(it) }
        }
        if (buffer.remaining() < length) { buffer.reset(); return null }

        val payload = ByteArray(length)
        buffer.get(payload)
        if (mask != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return WSFrame(opcode, payload)
    }

    private data class WSFrame(val opcode: Int, val payload: ByteArray)

    /** Public so the message handler can type references in method signatures. */
    class WSConnection(val channel: SocketChannel, val id: Long) {
        @Volatile var handshakeComplete = false
        var clientId = ""
        val receiveBuffer: ByteBuffer = ByteBuffer.allocate(16384)
        val writeQueue = ConcurrentLinkedQueue<ByteBuffer>()
        fun close() { runCatching { channel.close() } }
    }

    companion object {
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val OPCODE_TEXT = 0x1
        private const val OPCODE_BINARY = 0x2
        private const val OPCODE_CLOSE = 0x8
        private const val OPCODE_PING = 0x9
        private const val OPCODE_PONG = 0xA

        private const val HTTP_UPGRADE_RESPONSE =
            "HTTP/1.1 101 Switching Protocols\r\n" +
            "Upgrade: websocket\r\n" +
            "Connection: Upgrade\r\n" +
            "Sec-WebSocket-Accept: %s\r\n" +
            "\r\n"

        // Shared across server instances, but bounded so a slow SAF provider cannot retain
        // an unlimited number of WebSocket request closures and JSON payloads.
        private val requestExecutor = ThreadPoolExecutor(
            2, 4, 30L, TimeUnit.SECONDS,
            ArrayBlockingQueue<Runnable>(64),
            { task -> Thread(task, "codespace-uwb-request").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()
        )
    }
}
