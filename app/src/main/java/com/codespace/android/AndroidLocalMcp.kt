package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** MCP Streamable HTTP client. Credentials are memory-only and never written to workspace config. */
internal object AndroidLocalMcp {
    private data class Server(
        val id: String,
        val label: String,
        val endpoint: String,
        @Volatile var token: String,
        @Volatile var sessionId: String = "",
        @Volatile var protocol: String = "2025-03-26",
        val counter: AtomicLong = AtomicLong(1),
        @Volatile var connected: Boolean = false
    )
    private data class StdioServer(
        val id: String,
        val label: String,
        val executable: File,
        val process: Process,
        val writer: java.io.BufferedWriter,
        val onExit: (() -> Boolean)? = null,
        val exitLock: Any = Any(),
        var exitHandled: Boolean = false,
        var finalExportPending: Boolean = false,
        val pending: ConcurrentHashMap<Long, java.util.concurrent.CompletableFuture<JSONObject>> = ConcurrentHashMap(),
        val events: java.util.concurrent.LinkedBlockingQueue<JSONObject> = java.util.concurrent.LinkedBlockingQueue(500),
        val counter: AtomicLong = AtomicLong(1),
        @Volatile var protocol: String = "2025-03-26"
    )
    private val servers = ConcurrentHashMap<String, Server>()
    private val stdioServers = ConcurrentHashMap<String, StdioServer>()
    private const val MAX_BODY = 2_000_000

    private fun validateEndpoint(raw: String): String {
        require(raw.length in 9..2048) { "MCP endpoint must be a valid HTTPS URL" }
        val u = URL(raw)
        require(u.protocol.equals("https", true) || (u.protocol.equals("http", true) && (u.host.equals("localhost", true) || u.host == "127.0.0.1"))) { "MCP servers must use HTTPS (HTTP is only allowed for localhost)" }
        require(u.userInfo == null && u.host.isNotBlank()) { "MCP endpoint cannot include URL credentials" }
        if (!u.host.equals("localhost", true) && u.host != "127.0.0.1") {
            AndroidNetworkGuard.requirePublicHost(u.host)
        }
        return u.toExternalForm()
    }
    private fun post(s: Server, message: JSONObject): JSONObject {
        val conn = URL(s.endpoint).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"; conn.connectTimeout = 12000; conn.readTimeout = 30000; conn.instanceFollowRedirects = false
            conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json"); conn.setRequestProperty("Accept", "application/json, text/event-stream")
            conn.setRequestProperty("MCP-Protocol-Version", s.protocol)
            if (s.sessionId.isNotBlank()) conn.setRequestProperty("Mcp-Session-Id", s.sessionId)
            if (s.token.isNotBlank()) conn.setRequestProperty("Authorization", if (s.token.startsWith("Bearer ")) s.token else "Bearer ${s.token}")
            val bytes = message.toString().toByteArray(StandardCharsets.UTF_8); require(bytes.size <= MAX_BODY) { "MCP request exceeds 2 MB" }
            conn.setFixedLengthStreamingMode(bytes.size); conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code in 300..399) throw IllegalStateException("MCP server returned a redirect; configure the final HTTPS endpoint directly")
            val sid = conn.getHeaderField("Mcp-Session-Id") ?: conn.getHeaderField("MCP-Session-Id")
            if (!sid.isNullOrBlank()) s.sessionId = sid.take(512)
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { input -> val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); var n: Int; while (input.read(b).also { n = it } > 0) { require(out.size() + n <= MAX_BODY) { "MCP response exceeds 2 MB" }; out.write(b, 0, n) }; String(out.toByteArray(), StandardCharsets.UTF_8) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("MCP HTTP $code: ${text.take(1000)}")
            if (text.isBlank()) return JSONObject().put("accepted", true)
            val response = if (text.trimStart().startsWith("data:") || text.contains("\ndata:") || text.startsWith(":") || text.contains("\n\n")) {
                val messages = mutableListOf<JSONObject>()
                val dataLines = mutableListOf<String>()
                fun flushEvent() {
                    if (dataLines.isNotEmpty()) {
                        val data = dataLines.joinToString("\n").trim()
                        if (data.isNotBlank() && data != "[DONE]") runCatching { JSONObject(data) }.getOrNull()?.let { messages.add(it) }
                        dataLines.clear()
                    }
                }
                text.lineSequence().forEach { rawLine ->
                    val line = rawLine.removeSuffix("\r")
                    when {
                        line.isBlank() -> flushEvent()
                        line.startsWith(":") -> Unit
                        line.startsWith("data:") -> dataLines.add(line.removePrefix("data:").removePrefix(" "))
                    }
                }
                flushEvent()
                val requestId = message.opt("id")?.toString()
                messages.firstOrNull { requestId != null && it.opt("id")?.toString() == requestId } ?: messages.lastOrNull() ?: JSONObject()
            } else JSONObject(text.trim())
            if (response.has("error")) throw IllegalStateException("MCP error: ${response.optJSONObject("error")?.optString("message", "request failed") ?: "request failed"}")
            return response.optJSONObject("result") ?: response
        } finally { conn.disconnect() }
    }
    private fun rpc(s: Server, method: String, params: JSONObject = JSONObject()): JSONObject {
        val id = s.counter.getAndIncrement()
        val response = post(s, JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))
        return response
    }
    fun connect(idRaw: String, labelRaw: String, endpointRaw: String, tokenRaw: String): JSONObject {
        val id = idRaw.trim(); require(id.matches(Regex("^[A-Za-z0-9_-]{1,48}$"))) { "MCP server ID is invalid" }
        val endpoint = validateEndpoint(endpointRaw.trim())
        require(tokenRaw.length <= 4000) { "MCP token is too long" }
        val s = Server(id, labelRaw.trim().ifBlank { id }.take(80), endpoint, tokenRaw.trim())
        val initParams = JSONObject().put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "CodeSpace Android").put("version", "3.18.4"))
        var initialized: JSONObject? = null
        var lastError: Exception? = null
        for (version in listOf("2025-03-26", "2024-11-05")) {
            s.protocol = version
            try {
                initialized = rpc(s, "initialize", JSONObject(initParams.toString()).put("protocolVersion", version))
                break
            } catch (e: Exception) { lastError = e }
        }
        val init = initialized ?: throw IllegalStateException("MCP initialize failed for supported protocol versions: ${lastError?.message ?: "unknown error"}")
        s.protocol = init.optString("protocolVersion", s.protocol)
        post(s, JSONObject().put("jsonrpc", "2.0").put("method", "notifications/initialized").put("params", JSONObject()))
        s.connected = true; servers[id] = s
        val tools = listTools(id)
        return JSONObject().put("connected", true).put("id", id).put("name", s.label).put("label", s.label).put("transport", "streamable-http").put("protocolVersion", s.protocol).put("tools", tools.optJSONArray("tools") ?: JSONArray())
    }
    private fun stopStdioProcess(process: Process): Boolean {
        if (!process.isAlive) return true
        runCatching { process.destroy() }
        val graceful = runCatching { process.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (graceful || !process.isAlive) return true
        runCatching { process.destroyForcibly() }
        val forced = runCatching { process.waitFor(800, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrDefault(false)
        return forced || !process.isAlive
    }

    private fun stdioRpc(s: StdioServer, method: String, params: JSONObject = JSONObject(), notification: Boolean = false): JSONObject {
        require(s.process.isAlive) { "MCP stdio server process has exited" }
        val id = if (notification) null else s.counter.getAndIncrement()
        val message = JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params)
        val future = if (id != null) java.util.concurrent.CompletableFuture<JSONObject>().also { s.pending[id] = it } else null
        if (id != null) message.put("id", id)
        val line = message.toString(); require(line.toByteArray(StandardCharsets.UTF_8).size <= MAX_BODY) { "MCP stdio request exceeds 2 MB" }
        try {
            synchronized(s.writer) { s.writer.write(line); s.writer.newLine(); s.writer.flush() }
            if (future == null) return JSONObject().put("accepted", true)
            val response = future.get(15, java.util.concurrent.TimeUnit.SECONDS)
            if (response.has("error")) throw IllegalStateException("MCP stdio error: ${response.optJSONObject("error")?.optString("message", "request failed") ?: "request failed"}")
            return response.optJSONObject("result") ?: response
        } catch (e: Exception) { if (id != null) s.pending.remove(id); throw e }
    }

    fun connectStdio(idRaw: String, labelRaw: String, executableRaw: String, args: List<String>, cwdRaw: String, workspace: File, onExit: (() -> Boolean)? = null): JSONObject {
        val id = idRaw.trim(); require(id.matches(Regex("^[A-Za-z0-9_-]{1,48}$"))) { "MCP server ID is invalid" }
        require(!servers.containsKey(id) && !stdioServers.containsKey(id)) { "MCP session ID is already in use" }
        val binRoot = File(workspace, ".codespace-tools/bin").canonicalFile
        val executable = File(executableRaw).let { if (it.isAbsolute) it else File(binRoot, executableRaw) }.canonicalFile
        require(executable.path.startsWith(binRoot.path + File.separator) && executable.isFile && executable.canExecute()) { "MCP stdio executable must be an executable file inside .codespace-tools/bin" }
        require(args.size <= 32 && args.sumOf { it.length } <= 8192 && args.all { it.length <= 1024 && !it.contains('\u0000') }) { "MCP stdio arguments exceed limits" }
        val cwd = File(cwdRaw.ifBlank { workspace.absolutePath }).canonicalFile
        require(cwd.isDirectory && (cwd.path == workspace.canonicalPath || cwd.path.startsWith(workspace.canonicalPath + File.separator))) { "MCP working directory must be inside the Local workspace" }
        val process = ProcessBuilder(listOf(executable.absolutePath) + args).directory(cwd).redirectErrorStream(false).apply {
            AndroidChildProcessEnvironment.configure(this, linkedMapOf(
                "HOME" to workspace.canonicalPath,
                "TMPDIR" to System.getProperty("java.io.tmpdir"),
                "PWD" to cwd.absolutePath,
                "PATH" to (binRoot.absolutePath + ":/system/bin:/system/xbin:/apex/com.android.runtime/bin"),
                "LANG" to "C.UTF-8"
            ))
        }.start()
        val server = StdioServer(id, labelRaw.trim().ifBlank { id }.take(80), executable, process, process.outputStream.bufferedWriter(StandardCharsets.UTF_8), onExit)
        stdioServers[id] = server
        Thread({
            try {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines -> lines.forEach { line ->
                    if (line.length > MAX_BODY) throw IllegalStateException("MCP stdio response line exceeds 2 MB")
                    val message = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                    val responseId = message.optLong("id", Long.MIN_VALUE)
                    val pending = if (responseId != Long.MIN_VALUE) server.pending.remove(responseId) else null
                    if (pending != null) pending.complete(message) else server.events.offer(message)
                } }
            } catch (_: Exception) { }
            finally {
                // A broken/closed stdout stream must not leave the server running while the
                // SAF final export starts. Stop the direct child before taking the final snapshot.
                val processStopped = stopStdioProcess(process)
                server.pending.values.forEach { it.completeExceptionally(IllegalStateException("MCP stdio process exited")) }
                server.pending.clear()
                // Flush the SAF execution mirror only after the direct process has stopped.
                // Keep the session registered if termination or final export fails.
                synchronized(server.exitLock) {
                    if (!server.exitHandled) {
                        server.exitHandled = true
                        val exportOk = if (processStopped) runCatching { server.onExit?.invoke() ?: true }.getOrDefault(false) else false
                        server.finalExportPending = !exportOk
                    }
                    if (processStopped && !server.finalExportPending) stdioServers.remove(id, server)
                }
            }
        }, "codespace-mcp-stdio-${id.take(8)}").apply { isDaemon = true; start() }
        Thread({ runCatching { process.errorStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines -> lines.forEach { _ -> } } } }, "codespace-mcp-stderr-${id.take(8)}").apply { isDaemon = true; start() }
        try {
            val initParams = JSONObject().put("capabilities", JSONObject()).put("clientInfo", JSONObject().put("name", "CodeSpace Android").put("version", "3.18.4"))
            var initialized: JSONObject? = null; var lastError: Exception? = null
            for (version in listOf("2025-03-26", "2024-11-05")) {
                server.protocol = version
                try { initialized = stdioRpc(server, "initialize", JSONObject(initParams.toString()).put("protocolVersion", version)); break }
                catch (e: Exception) { lastError = e }
            }
            val response = initialized ?: throw IllegalStateException("MCP stdio initialize failed: ${lastError?.message ?: "unknown error"}")
            server.protocol = response.optString("protocolVersion", server.protocol)
            stdioRpc(server, "notifications/initialized", JSONObject(), notification = true)
            val toolResult = listTools(id)
            return JSONObject().put("connected", true).put("transport", "stdio").put("id", id).put("label", server.label).put("protocolVersion", server.protocol).put("tools", toolResult.optJSONArray("tools") ?: JSONArray())
        } catch (e: Exception) { disconnect(id); throw e }
    }

    fun isStdio(id: String): Boolean = stdioServers.containsKey(id)

    fun isStdioAlive(id: String): Boolean = stdioServers[id]?.process?.isAlive == true

    fun hasLiveStdioSessions(): Boolean = stdioServers.values.any { it.process.isAlive }

    fun list(): JSONObject {
        val out = JSONArray(); servers.values.sortedBy { it.id }.forEach { s -> out.put(JSONObject().put("id", s.id).put("name", s.label).put("label", s.label).put("endpoint", s.endpoint).put("transport", "streamable-http").put("connected", s.connected).put("protocolVersion", s.protocol).put("session", s.sessionId.isNotBlank())) }
        stdioServers.values.sortedBy { it.id }.forEach { s -> out.put(JSONObject().put("id", s.id).put("name", s.label).put("label", s.label).put("executable", s.executable.name).put("transport", "stdio").put("connected", s.process.isAlive).put("protocolVersion", s.protocol)) }
        return JSONObject().put("servers", out)
    }
    fun listTools(id: String): JSONObject {
        val stdio = stdioServers[id]
        if (stdio != null) {
            val all = JSONArray(); val result = stdioRpc(stdio, "tools/list"); val rows = result.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until rows.length()) if (rows.optJSONObject(i) != null && all.length() < 500) all.put(rows.getJSONObject(i))
            return JSONObject().put("id", id).put("tools", all).put("count", all.length()).put("truncated", false)
        }
        val s = servers[id] ?: throw IllegalArgumentException("MCP server is not connected")
        val all = JSONArray(); var cursor = ""; var pages = 0
        do {
            val p = JSONObject(); if (cursor.isNotBlank()) p.put("cursor", cursor)
            val result = rpc(s, "tools/list", p); val rows = result.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until rows.length()) if (rows.optJSONObject(i) != null && all.length() < 500) all.put(rows.getJSONObject(i))
            cursor = result.optString("nextCursor", ""); pages++
        } while (cursor.isNotBlank() && pages < 10 && all.length() < 500)
        return JSONObject().put("id", id).put("tools", all).put("count", all.length()).put("truncated", cursor.isNotBlank())
    }
    fun callTool(id: String, name: String, args: JSONObject): JSONObject {
        val stdio = stdioServers[id]
        if (stdio != null) {
            require(name.matches(Regex("^[A-Za-z0-9_.:-]{1,128}$"))) { "Invalid MCP tool name" }
            require(args.toString().toByteArray(StandardCharsets.UTF_8).size <= 256_000) { "MCP tool arguments exceed 256 KB" }
            val result = stdioRpc(stdio, "tools/call", JSONObject().put("name", name).put("arguments", args))
            return JSONObject().put("server", id).put("tool", name).put("result", result)
        }
        val s = servers[id] ?: throw IllegalArgumentException("MCP server is not connected")
        require(name.matches(Regex("^[A-Za-z0-9_.:-]{1,128}$"))) { "Invalid MCP tool name" }
        require(args.toString().toByteArray(StandardCharsets.UTF_8).size <= 256_000) { "MCP tool arguments exceed 256 KB" }
        val result = rpc(s, "tools/call", JSONObject().put("name", name).put("arguments", args))
        return JSONObject().put("server", id).put("tool", name).put("result", result)
    }
    fun disconnect(id: String): JSONObject {
        val stdio = stdioServers[id]
        if (stdio != null) {
            runCatching { stdioRpc(stdio, "exit", JSONObject(), notification = true) }
            val processStopped = stopStdioProcess(stdio.process)
            stdio.pending.values.forEach { it.completeExceptionally(IllegalStateException("MCP disconnected")) }; stdio.pending.clear()
            synchronized(stdio.exitLock) {
                if (processStopped) {
                    // An explicit disconnect retries a prior failed final export, including
                    // after the Activity that originally owned the SAF tree was recreated.
                    val exportOk = runCatching { stdio.onExit?.invoke() ?: true }.getOrDefault(false)
                    stdio.exitHandled = true
                    stdio.finalExportPending = !exportOk
                }
                if (processStopped && !stdio.finalExportPending) stdioServers.remove(id, stdio)
            }
            return JSONObject().put("disconnected", processStopped).put("finalExportPending", stdio.finalExportPending).put("id", id)
        }
        val s = servers.remove(id) ?: return JSONObject().put("disconnected", false).put("id", id)
        if (s.sessionId.isNotBlank()) runCatching { val c = URL(s.endpoint).openConnection() as HttpURLConnection; c.requestMethod = "DELETE"; c.connectTimeout = 3000; c.readTimeout = 3000; c.setRequestProperty("Mcp-Session-Id", s.sessionId); if (s.token.isNotBlank()) c.setRequestProperty("Authorization", "Bearer ${s.token.removePrefix("Bearer ")}"); c.responseCode; c.disconnect() }
        s.token = ""; s.connected = false
        return JSONObject().put("disconnected", true).put("id", id)
    }
    fun clear() { (servers.keys + stdioServers.keys).toSet().forEach { disconnect(it) } }
}
