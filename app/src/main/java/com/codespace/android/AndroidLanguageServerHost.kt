package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Android Local LSP process and protocol host.
 * Direct executables must be installed in the app-private tools directory; Node-based
 * servers may use a validated JS entrypoint in Local node_modules and the packaged runner.
 * This is process supervision, not an OS sandbox and not a bundled language server.
 */
internal object AndroidLanguageServerHost {
    private const val MAX_SESSIONS = 4
    private const val MAX_TRACKED_SESSIONS = 32
    private const val MAX_OPEN_DOCUMENTS = 100
    private const val MAX_MESSAGE = 256 * 1024
    private const val MAX_HEADER = 8192
    private const val MAX_QUEUED_MESSAGES = 200
    private const val MAX_QUEUE_BYTES = 1_000_000
    private const val MAX_CAPTURE = 256_000
    private const val MAX_DOCUMENT = 512_000
    private const val MAX_PENDING_REQUESTS = 100
    private const val MAX_CANCELLED_REQUESTS = 100
    private const val CANCELLED_REQUEST_TTL_MS = 10 * 60 * 1000L

    private data class Document(var version: Int, val languageId: String, var text: String)
    private data class Session(
        val id: String,
        val language: String,
        val process: Process,
        val cwd: File,
        val startedAt: Long,
        val output: StringBuilder = StringBuilder(),
        val protocolError: StringBuilder = StringBuilder(),
        val alive: AtomicBoolean = AtomicBoolean(true),
        // Distinguish a deliberate stop from an unexpected process exit so the UI
        // does not spend crash-recovery budget on normal shutdowns.
        val stopRequested: AtomicBoolean = AtomicBoolean(false),
        val stopping: AtomicBoolean = AtomicBoolean(false),
        val initialized: AtomicBoolean = AtomicBoolean(false),
        val stopLock: Any = Any(),
        val writeLock: Any = Any(),
        // Correlate pending, completed and cancelled JSON-RPC requests atomically.
        val responseLock: Any = Any(),
        val pendingRequests: MutableSet<String> = ConcurrentHashMap.newKeySet<String>(),
        val cancelledRequests: ConcurrentHashMap<String, Long> = ConcurrentHashMap(),
        val queueLock: java.lang.Object = java.lang.Object(),
        val inbound: ArrayDeque<JSONObject> = ArrayDeque(),
        val responses: ConcurrentHashMap<String, JSONObject> = ConcurrentHashMap(),
        val diagnostics: ConcurrentHashMap<String, JSONObject> = ConcurrentHashMap(),
        val documents: ConcurrentHashMap<String, Document> = ConcurrentHashMap(),
        val nextRequest: AtomicLong = AtomicLong(1),
        var queuedBytes: Int = 0,
        val stdin: OutputStream = BufferedOutputStream(process.outputStream)
    )

    private val sessions = ConcurrentHashMap<String, Session>()
    // At most four sessions are active and each owns exactly two blocking readers.
    // Bound both worker count and backlog so a broken child process cannot grow threads forever.
    private val readers = ThreadPoolExecutor(
        8, 8, 30L, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(8),
        { task -> Thread(task, "codespace-lsp-reader").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    @Synchronized
    fun start(root: File, id: String, language: String, executable: String, args: List<String>, nodeRunner: File? = null): JSONObject {
        trimExitedSessions()
        require(sessions.size < MAX_TRACKED_SESSIONS) { "Language-server history is full; stop or restart CodeSpace to clear old sessions" }
        require(id.matches(Regex("^[a-zA-Z0-9_-]{8,48}$"))) { "Invalid language-server session ID" }
        require(language.matches(Regex("^[a-zA-Z0-9_+-]{1,32}$"))) { "Invalid language ID" }
        require(!sessions.containsKey(id)) { "Session ID already exists" }
        require(sessions.values.count { it.alive.get() && it.process.isAlive } < MAX_SESSIONS) { "At most $MAX_SESSIONS language servers may run" }
        require(args.size <= 32 && args.all { it.length <= 1024 && !it.contains('\u0000') }) { "Invalid language-server arguments" }
        val cwd = root.canonicalFile
        require(cwd.isDirectory) { "Local workspace is unavailable" }
        val tools = File(cwd, ".codespace-tools/bin").canonicalFile
        val nodeMode = executable.trim() == "node"
        val command: List<String>
        val runner: File?
        if (nodeMode) {
            require(args.isNotEmpty()) { "Node LSP configuration must provide a JavaScript entrypoint as its first argument" }
            runner = nodeRunner?.canonicalFile ?: throw IllegalStateException("The bundled Android Node runner is unavailable")
            require(runner.isFile && runner.canExecute() && runner.name == "libcodespace-node-runner.so") {
                "The bundled Android Node runner is missing or not executable"
            }
            val entrypointRaw = args.first()
            val entrypointFile = File(entrypointRaw).let { if (it.isAbsolute) it else File(cwd, entrypointRaw) }.canonicalFile
            require(entrypointFile.path.startsWith(cwd.path + File.separator) && entrypointFile.isFile) {
                "Node language-server entrypoint must be an existing file inside the Local workspace"
            }
            val scriptExtension = entrypointFile.extension.lowercase()
            val nodeShebang = if (scriptExtension.isBlank()) runCatching {
                entrypointFile.bufferedReader().use { it.readLine()?.trim()?.let { line -> line.startsWith("#!") && line.contains("node", true) } == true }
            }.getOrDefault(false) else false
            require(scriptExtension in setOf("js", "cjs", "mjs") || nodeShebang) {
                "Node language-server entrypoint must be a .js, .cjs, .mjs file or a Node-shebang npm entrypoint (not a shell shim)"
            }
            command = listOf(runner.absolutePath, entrypointFile.absolutePath) + args.drop(1)
        } else {
            val binary = File(executable).canonicalFile
            require(binary.path.startsWith(tools.path + File.separator)) { "Language-server executable must be inside .codespace-tools/bin or use executable=\"node\" for an npm-installed JavaScript server" }
            require(binary.isFile && binary.canExecute()) { "Language-server executable is missing or not executable" }
            command = listOf(binary.absolutePath) + args
            runner = null
        }
        val home = File(cwd, ".codespace-home").apply { if (!exists()) mkdirs() }
        val tmp = File(cwd, ".codespace-tmp").apply { if (!exists()) mkdirs() }
        require(home.isDirectory && tmp.isDirectory) { "Could not create private language-server home and temporary directories" }
        val workspacePrefix = cwd.path + File.separator
        val homePath = home.canonicalPath
        val tmpPath = tmp.canonicalPath
        require(homePath.startsWith(workspacePrefix) && tmpPath.startsWith(workspacePrefix) &&
            !java.nio.file.Files.isSymbolicLink(home.toPath()) && !java.nio.file.Files.isSymbolicLink(tmp.toPath())) {
            "Language-server home and temporary directories must remain inside the Local workspace and cannot be symlinks"
        }
        val childEnvironment = linkedMapOf(
            "HOME" to homePath,
            "TMPDIR" to tmpPath,
            "PWD" to cwd.absolutePath,
            "PATH" to (tools.absolutePath + ":" + File(cwd, "node_modules/.bin").absolutePath + ":/system/bin:/system/xbin"),
            "LANG" to "C.UTF-8"
        )
        if (runner != null) {
            childEnvironment["CODESPACE_NODE_EXECUTABLE"] = runner.absolutePath
            childEnvironment["NODE_COMPILE_CACHE"] = File(tmpPath, "node-compile-cache").absolutePath
            childEnvironment["NODE_OPTIONS"] = "--max-old-space-size=384"
            childEnvironment["UV_THREADPOOL_SIZE"] = "4"
        }
        val process = ProcessBuilder(command)
            .directory(cwd)
            .redirectErrorStream(false) // stdout is reserved for LSP frames; stderr is diagnostic text.
            .apply { AndroidChildProcessEnvironment.configure(this, childEnvironment) }
            .start()
        val session = Session(id, language, process, cwd, System.currentTimeMillis())
        sessions[id] = session
        try {
            readers.execute { readProtocol(session) }
            readers.execute { readStderr(session) }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            sessions.remove(id, session)
            session.alive.set(false)
            runCatching { process.destroy() }
            runCatching { if (process.isAlive) process.destroyForcibly() }
            throw IllegalStateException("Language-server reader capacity is busy; stop an unused session and retry")
        }
        return status(id)
    }

    private fun readProtocol(session: Session) {
        try {
            BufferedInputStream(session.process.inputStream).use { input ->
                while (session.alive.get()) {
                    val frame = readFrame(input) ?: break
                    val message = JSONObject(String(frame, StandardCharsets.UTF_8))
                    require(message.optString("jsonrpc") == "2.0") { "Language server emitted a non-JSON-RPC message" }
                    enqueue(session, message)
                }
            }
        } catch (e: Exception) {
            synchronized(session.protocolError) {
                session.protocolError.append((e.message ?: e.javaClass.simpleName).take(1000))
                if (session.protocolError.length > 4000) session.protocolError.delete(0, session.protocolError.length - 4000)
            }
        } finally {
            // During an intentional shutdown, stdout may close before the process has
            // finished handling the exit notification. Let stopSession() own the bounded
            // wait and escalation instead of racing it with an unconditional destroy().
            if (!session.stopRequested.get()) {
                session.alive.set(false)
                if (session.process.isAlive) session.process.destroy()
            } else if (!session.process.isAlive) {
                session.alive.set(false)
            }
            synchronized(session.queueLock) { session.queueLock.notifyAll() }
        }
    }

    private fun readStderr(session: Session) {
        try {
            session.process.errorStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    synchronized(session.output) {
                        session.output.append(line).append('\n')
                        if (session.output.length > MAX_CAPTURE) session.output.delete(0, session.output.length - MAX_CAPTURE)
                    }
                }
            }
        } catch (_: Exception) { }
    }

    /** Reads one LSP frame; Content-Length is measured in UTF-8 bytes, not characters. */
    private fun readFrame(input: InputStream): ByteArray? {
        val headerBytes = ByteArrayOutputStream()
        var matched = 0
        val terminator = intArrayOf(13, 10, 13, 10)
        while (headerBytes.size() <= MAX_HEADER) {
            val next = input.read()
            if (next < 0) {
                if (headerBytes.size() == 0) return null
                throw EOFException("Language server closed during LSP headers")
            }
            headerBytes.write(next)
            matched = when {
                next == terminator[matched] -> matched + 1
                next == 13 -> 1
                else -> 0
            }
            if (matched == 4) break
        }
        require(matched == 4 && headerBytes.size() <= MAX_HEADER) { "LSP header exceeded $MAX_HEADER bytes or was malformed" }
        val header = String(headerBytes.toByteArray(), StandardCharsets.US_ASCII)
        val lengths = header.split("\r\n").mapNotNull { line ->
            val colon = line.indexOf(':')
            if (colon <= 0 || !line.substring(0, colon).trim().equals("Content-Length", true)) null
            else line.substring(colon + 1).trim().toIntOrNull() ?: throw IllegalArgumentException("Invalid LSP Content-Length")
        }
        require(lengths.size == 1) { "LSP frame must contain exactly one Content-Length header" }
        val size = lengths.single()
        require(size in 1..MAX_MESSAGE) { "LSP frame size must be between 1 and $MAX_MESSAGE bytes" }
        val body = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val count = input.read(body, offset, size - offset)
            if (count < 0) throw EOFException("Language server closed during LSP message body")
            offset += count
        }
        return body
    }

    private fun enqueue(session: Session, message: JSONObject) {
        val encodedSize = message.toString().toByteArray(StandardCharsets.UTF_8).size
        val method = message.optString("method", "")
        if (method == "textDocument/publishDiagnostics") {
            val params = message.optJSONObject("params") ?: JSONObject()
            val uri = params.optString("uri", "")
            if (uri.isNotBlank()) {
                if (session.diagnostics.size >= MAX_OPEN_DOCUMENTS) session.diagnostics.keys.firstOrNull { it != uri }?.let { session.diagnostics.remove(it) }
                session.diagnostics[uri] = JSONObject(params.toString())
            }
        }
        if (message.has("id") && !message.isNull("id") && method.isBlank() && (message.has("result") || message.has("error"))) {
            val responseId = message.opt("id").toString()
            var responseOverflow = false
            synchronized(session.responseLock) {
                session.pendingRequests.remove(responseId)
                // A timed-out request is still required to receive its protocol response,
                // but the client no longer needs to retain that late result in its poll map.
                if (session.cancelledRequests.remove(responseId) == null) {
                    // Never clear pending responses to make room: callers may be waiting.
                    if (session.responses.size >= MAX_PENDING_REQUESTS && !session.responses.containsKey(responseId)) {
                        responseOverflow = true
                    } else {
                        session.responses[responseId] = JSONObject(message.toString())
                    }
                }
            }
            if (responseOverflow) {
                failProtocolSession(session, "Language server exceeded the $MAX_PENDING_REQUESTS-response buffer; session stopped to avoid losing a pending response")
                return
            }
        }
        synchronized(session.queueLock) {
            // LSP messages are ordered protocol events. Dropping the oldest message can
            // silently lose a request/response or document notification and desynchronize
            // the editor. Fail closed instead of evicting data when either bound is reached.
            if (encodedSize > MAX_QUEUE_BYTES ||
                session.inbound.size >= MAX_QUEUED_MESSAGES ||
                session.queuedBytes + encodedSize > MAX_QUEUE_BYTES) {
                failProtocolSession(session, "Language-server message queue exceeded its safety limit; session stopped without dropping queued messages")
                return
            }
            session.inbound.addLast(JSONObject(message.toString()))
            session.queuedBytes += encodedSize
            session.queueLock.notifyAll()
        }
    }

    private fun failProtocolSession(session: Session, reason: String) {
        synchronized(session.protocolError) {
            if (session.protocolError.isNotEmpty()) session.protocolError.append('\n')
            session.protocolError.append(reason.take(1000))
            if (session.protocolError.length > 4000) session.protocolError.delete(0, session.protocolError.length - 4000)
        }
        session.alive.set(false)
        runCatching { session.process.destroy() }
        synchronized(session.queueLock) { session.queueLock.notifyAll() }
    }

    /** Android's public java.lang.Process API does not expose pid(); read it reflectively when available. */
    private fun processId(process: Process): Int =
        runCatching { (Process::class.java.getMethod("pid").invoke(process) as Long).toInt() }.getOrDefault(-1)

    fun status(id: String): JSONObject {
        val s = sessions[id] ?: return JSONObject().put("available", false).put("id", id)
        val alive = s.alive.get() && s.process.isAlive
        return JSONObject().put("available", true).put("id", s.id).put("language", s.language)
            .put("running", alive).put("processAlive", s.process.isAlive).put("pid", processId(s.process)).put("cwd", s.cwd.absolutePath)
            .put("startedAt", s.startedAt)
            .put("transport", if (s.language.isNotBlank()) "stdio" else "unknown")
            .put("exitCode", if (alive) JSONObject.NULL else runCatching { s.process.exitValue() }.getOrNull() ?: JSONObject.NULL)
            .put("stderr", synchronized(s.output) { s.output.toString().takeLast(12000) })
            .put("protocolError", synchronized(s.protocolError) { s.protocolError.toString().takeLast(2000) })
            .put("queuedMessages", synchronized(s.queueLock) { s.inbound.size })
            .put("pendingResponses", s.responses.size).put("openDocuments", s.documents.size)
            .put("diagnosticDocuments", s.diagnostics.size)
            .put("stopRequested", s.stopRequested.get())
            .put("stopping", s.stopping.get())
            .put("initialized", s.initialized.get())
    }

    fun list(): JSONObject {
        val rows = JSONArray()
        sessions.keys.sorted().forEach { rows.put(status(it)) }
        return JSONObject().put("servers", rows).put("maxSessions", MAX_SESSIONS)
    }

    private fun writeMessageLocked(s: Session, message: JSONObject): Int {
        val payload = message.toString().toByteArray(StandardCharsets.UTF_8)
        require(payload.size in 1..MAX_MESSAGE) { "LSP message exceeds $MAX_MESSAGE bytes" }
        val header = "Content-Length: ${payload.size}\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
        s.stdin.write(header)
        s.stdin.write(payload)
        s.stdin.flush()
        return payload.size
    }

    fun send(id: String, message: JSONObject): JSONObject {
        val s = requireSession(id)
        require(message.optString("jsonrpc") == "2.0") { "LSP message must use JSON-RPC 2.0" }
        require(message.has("method") || message.has("result") || message.has("error")) { "LSP message needs method, result or error" }
        require(!message.has("method") || message.optString("method").length in 1..160) { "Invalid LSP method" }
        var payloadSize = 0
        synchronized(s.writeLock) {
            require(!s.stopping.get()) { "Language server is shutting down" }
            require(s.alive.get() && s.process.isAlive) { "Language server is not running" }
            payloadSize = writeMessageLocked(s, message)
        }
        return JSONObject().put("sent", true).put("id", id).put("bytes", payloadSize)
    }

    fun request(id: String, method: String, params: JSONObject = JSONObject()): JSONObject {
        require(method.matches(Regex("^[A-Za-z0-9/.\$_-]{1,160}$"))) { "Invalid LSP method" }
        val s = requireSession(id)
        val requestId = "codespace-${s.nextRequest.getAndIncrement()}"
        synchronized(s.responseLock) {
            require(s.pendingRequests.size + s.responses.size < MAX_PENDING_REQUESTS) { "Language server already has $MAX_PENDING_REQUESTS pending or uncollected responses" }
            s.pendingRequests.add(requestId)
        }
        try {
            val result = send(id, JSONObject().put("jsonrpc", "2.0").put("id", requestId).put("method", method).put("params", params))
            return result.put("requestId", requestId).put("method", method)
        } catch (error: Exception) {
            synchronized(s.responseLock) { s.pendingRequests.remove(requestId) }
            throw error
        }
    }

    /** Send the LSP cancellation notification and discard any result the caller has abandoned. */
    fun cancelRequest(id: String, requestId: String): JSONObject {
        require(requestId.matches(Regex("^codespace-[1-9][0-9]{0,17}$"))) { "Invalid language-server request ID" }
        val s = requireSession(id)
        var completed: JSONObject? = null
        var shouldCancel = false
        var trackingOverflow = false
        synchronized(s.responseLock) {
            completed = s.responses.remove(requestId)
            if (completed == null && s.pendingRequests.contains(requestId)) {
                val now = System.currentTimeMillis()
                // Servers that never answer cancellations must not exhaust this bookkeeping forever.
                s.cancelledRequests.entries.toList().forEach { entry ->
                    if (now - entry.value > CANCELLED_REQUEST_TTL_MS) s.cancelledRequests.remove(entry.key, entry.value)
                }
                if (s.cancelledRequests.size >= MAX_CANCELLED_REQUESTS) {
                    trackingOverflow = true
                } else {
                    s.pendingRequests.remove(requestId)
                    s.cancelledRequests[requestId] = now
                    shouldCancel = true
                }
            }
        }
        if (completed != null) {
            return JSONObject().put("cancelled", false).put("completed", true).put("response", completed)
        }
        if (trackingOverflow) {
            failProtocolSession(s, "Too many cancelled language-server requests are awaiting late responses")
            return JSONObject().put("cancelled", false).put("completed", false).put("error", "Cancellation tracking limit reached; session stopped safely")
        }
        if (!shouldCancel) {
            return JSONObject().put("cancelled", false).put("completed", false).put("pending", false)
        }
        try {
            notify(id, "$/cancelRequest", JSONObject().put("id", requestId))
        } catch (error: Exception) {
            // Keep the tombstone: a write can fail after the peer has received the
            // request bytes. If a late response arrives, it must not become an
            // orphaned entry in the ordinary response map.
            throw error
        }
        return JSONObject().put("cancelled", true).put("completed", false).put("requestId", requestId)
    }

    fun notify(id: String, method: String, params: JSONObject = JSONObject()): JSONObject {
        require(method.matches(Regex("^[A-Za-z0-9/.\$_-]{1,160}$"))) { "Invalid LSP method" }
        return send(id, JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))
    }

    fun initialize(id: String): JSONObject {
        val s = requireSession(id)
        val folders = JSONArray().put(JSONObject().put("uri", s.cwd.toURI().toString()).put("name", s.cwd.name))
        // Advertise only behavior the Android editor/bridge actually implements. Positions in
        // both JavaScript strings and Kotlin/JVM strings are UTF-16 code units.
        val capabilities = JSONObject()
            .put("general", JSONObject().put("positionEncodings", JSONArray().put("utf-16")))
            .put("textDocument", JSONObject()
                .put("synchronization", JSONObject().put("dynamicRegistration", false).put("didSave", true))
                .put("completion", JSONObject().put("completionItem", JSONObject().put("snippetSupport", false)))
                .put("hover", JSONObject().put("contentFormat", JSONArray().put("plaintext")))
                .put("definition", JSONObject()).put("references", JSONObject()).put("documentSymbol", JSONObject())
                .put("formatting", JSONObject()).put("rename", JSONObject()).put("signatureHelp", JSONObject()).put("codeAction", JSONObject()).put("documentHighlight", JSONObject()))
            .put("window", JSONObject().put("workDoneProgress", true))
            .put("workspace", JSONObject().put("applyEdit", true).put("workspaceFolders", true)
                .put("workspaceEdit", JSONObject().put("documentChanges", true).put("resourceOperations", JSONArray().put("create").put("rename").put("delete")).put("failureHandling", "textOnlyTransactional")))
        val params = JSONObject().put("processId", android.os.Process.myPid())
            .put("rootUri", s.cwd.toURI().toString()).put("rootPath", s.cwd.absolutePath)
            .put("workspaceFolders", folders).put("capabilities", capabilities)
        return request(id, "initialize", params)
    }

    fun initialized(id: String): JSONObject {
        val s = requireSession(id)
        val result = notify(id, "initialized", JSONObject())
        s.initialized.set(true)
        return result
    }

    fun documentUri(root: File, path: String): String {
        val f = File(root, path).canonicalFile
        val base = root.canonicalFile
        require(f.path.startsWith(base.path + File.separator) && f.isFile) { "Document must be an existing file inside the Local workspace" }
        require(f.length() <= MAX_DOCUMENT) { "LSP document exceeds $MAX_DOCUMENT bytes" }
        return f.toURI().toString()
    }

    fun openDocument(id: String, root: File, path: String, languageId: String, text: String): JSONObject {
        val s = requireSession(id)
        require(languageId.matches(Regex("^[A-Za-z0-9_+.-]{1,64}$"))) { "Invalid document language ID" }
        require(text.toByteArray(StandardCharsets.UTF_8).size <= MAX_DOCUMENT) { "LSP document exceeds $MAX_DOCUMENT bytes" }
        val uri = documentUri(root, path)
        require(!s.documents.containsKey(uri)) { "Document is already open in this language server" }
        require(s.documents.size < MAX_OPEN_DOCUMENTS) { "Language server has reached the $MAX_OPEN_DOCUMENTS open-document limit" }
        val doc = Document(1, languageId, text)
        s.documents[uri] = doc
        return notify(id, "textDocument/didOpen", JSONObject().put("textDocument", JSONObject()
            .put("uri", uri).put("languageId", languageId).put("version", doc.version).put("text", text)))
            .put("uri", uri).put("version", doc.version)
    }

    fun changeDocument(id: String, root: File, path: String, text: String): JSONObject {
        val s = requireSession(id)
        require(text.toByteArray(StandardCharsets.UTF_8).size <= MAX_DOCUMENT) { "LSP document exceeds $MAX_DOCUMENT bytes" }
        val uri = documentUri(root, path)
        val doc = s.documents[uri] ?: throw IllegalArgumentException("Document is not open in this language server")
        doc.version += 1
        doc.text = text
        return notify(id, "textDocument/didChange", JSONObject().put("textDocument", JSONObject().put("uri", uri).put("version", doc.version))
            .put("contentChanges", JSONArray().put(JSONObject().put("text", text))))
            .put("uri", uri).put("version", doc.version)
    }

    fun saveDocument(id: String, root: File, path: String, includeText: Boolean = false): JSONObject {
        val s = requireSession(id)
        val uri = documentUriForClose(root, path)
        require(s.documents.containsKey(uri)) { "Document is not open in this language server" }
        val params = JSONObject().put("textDocument", JSONObject().put("uri", uri))
        if (includeText) params.put("text", s.documents[uri]?.text ?: "")
        return notify(id, "textDocument/didSave", params).put("uri", uri)
    }

    fun closeDocument(id: String, root: File, path: String): JSONObject {
        val s = requireSession(id)
        val uri = documentUriForClose(root, path)
        require(s.documents.remove(uri) != null) { "Document is not open in this language server" }
        return notify(id, "textDocument/didClose", JSONObject().put("textDocument", JSONObject().put("uri", uri))).put("uri", uri)
    }

    private fun documentUriForClose(root: File, path: String): String {
        val f = File(root, path).canonicalFile
        val base = root.canonicalFile
        require(f.path.startsWith(base.path + File.separator)) { "Document path escapes the Local workspace" }
        return f.toURI().toString()
    }

    fun documentRequest(id: String, root: File, path: String, method: String, line: Int, character: Int, extra: JSONObject = JSONObject()): JSONObject {
        val uri = documentUriForClose(root, path)
        val params = JSONObject(extra.toString()).put("textDocument", JSONObject().put("uri", uri))
            .put("position", JSONObject().put("line", line.coerceAtLeast(0)).put("character", character.coerceAtLeast(0)))
        return request(id, method, params).put("uri", uri)
    }

    fun read(id: String, maxMessages: Int = 50, waitMs: Int = 0): JSONObject {
        val s = requireSession(id)
        val limit = maxMessages.coerceIn(1, 100)
        val until = System.currentTimeMillis() + waitMs.coerceIn(0, 1500)
        synchronized(s.queueLock) {
            while (s.inbound.isEmpty() && s.alive.get() && System.currentTimeMillis() < until) {
                val remaining = (until - System.currentTimeMillis()).coerceAtLeast(1)
                s.queueLock.wait(remaining)
            }
        }
        val messages = JSONArray()
        synchronized(s.queueLock) {
            repeat(minOf(limit, s.inbound.size)) {
                val item = s.inbound.removeFirst()
                s.queuedBytes = (s.queuedBytes - item.toString().toByteArray(StandardCharsets.UTF_8).size).coerceAtLeast(0)
                messages.put(item)
            }
        }
        return JSONObject().put("id", id).put("messages", messages).put("remaining", synchronized(s.queueLock) { s.inbound.size })
            .put("running", s.alive.get() && s.process.isAlive)
    }

    fun response(id: String, requestId: String, remove: Boolean = true): JSONObject {
        val s = requireSession(id)
        val found = synchronized(s.responseLock) {
            if (remove) s.responses.remove(requestId) else s.responses[requestId]
        }
        return JSONObject().put("id", id).put("requestId", requestId).put("ready", found != null).put("response", found ?: JSONObject.NULL)
    }

    fun diagnostics(id: String, uri: String? = null): JSONObject {
        val s = requireSession(id)
        val out = JSONArray()
        if (!uri.isNullOrBlank()) s.diagnostics[uri]?.let { out.put(JSONObject(it.toString())) }
        else s.diagnostics.keys.sorted().forEach { key -> s.diagnostics[key]?.let { out.put(JSONObject(it.toString())) } }
        return JSONObject().put("id", id).put("items", out).put("count", out.length())
    }

    private fun awaitResponse(session: Session, requestId: String, timeoutMs: Long): JSONObject? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(0))
        while (session.process.isAlive) {
            session.responses.remove(requestId)?.let { return it }
            val remainingNanos = deadline - System.nanoTime()
            if (remainingNanos <= 0L) break
            synchronized(session.queueLock) {
                if (!session.responses.containsKey(requestId)) {
                    val waitMs = TimeUnit.NANOSECONDS.toMillis(remainingNanos).coerceAtLeast(1L)
                    session.queueLock.wait(waitMs)
                }
            }
        }
        return session.responses.remove(requestId)
    }

    private fun waitForExit(session: Session, timeoutMs: Long): Boolean = try {
        session.process.waitFor(timeoutMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun stopSession(
        s: Session,
        shutdownTimeoutMs: Long,
        exitTimeoutMs: Long,
        terminateTimeoutMs: Long
    ): JSONObject = synchronized(s.stopLock) {
        // Do not rewrite the cause of a process that has already crashed. Mark only a
        // currently live session as intentionally stopped for frontend recovery accounting.
        val wasRunning = s.alive.get() && s.process.isAlive
        if (wasRunning) s.stopRequested.set(true)
        s.stopping.set(true)

        var shutdownResponseReceived = false
        var graceful = false
        var forced = false
        var failure = ""
        try {
            if (s.process.isAlive && wasRunning && s.initialized.get()) {
                val requestId = "codespace-shutdown-${s.nextRequest.getAndIncrement()}"
                val shutdown = JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", requestId)
                    .put("method", "shutdown")
                synchronized(s.writeLock) {
                    require(s.alive.get() && s.process.isAlive) { "Language server stopped before shutdown request" }
                    writeMessageLocked(s, shutdown)
                }
                val response = awaitResponse(s, requestId, shutdownTimeoutMs)
                if (response != null) {
                    shutdownResponseReceived = true
                    if (s.process.isAlive) {
                        // LSP requires the exit notification after the shutdown response.
                        synchronized(s.writeLock) {
                            if (s.process.isAlive) writeMessageLocked(s, JSONObject()
                                .put("jsonrpc", "2.0")
                                .put("method", "exit"))
                        }
                        runCatching { s.stdin.close() }
                        graceful = waitForExit(s, exitTimeoutMs)
                    }
                }
            } else if (s.process.isAlive && wasRunning) {
                // Initialization never completed: do not send shutdown/exit to a server
                // that has not entered the initialized lifecycle state.
                runCatching { s.stdin.close() }
                graceful = waitForExit(s, exitTimeoutMs)
            }
        } catch (e: Exception) {
            failure = (e.message ?: e.javaClass.simpleName).take(500)
        } finally {
            if (s.process.isAlive) {
                runCatching { s.stdin.close() }
                runCatching { s.process.destroy() }
                if (!waitForExit(s, terminateTimeoutMs)) {
                    forced = true
                    runCatching { s.process.destroyForcibly() }
                    waitForExit(s, terminateTimeoutMs)
                }
            }
            s.alive.set(false)
            synchronized(s.responseLock) {
                s.pendingRequests.clear()
                s.cancelledRequests.clear()
                s.responses.clear()
            }
            synchronized(s.queueLock) { s.queueLock.notifyAll() }
        }
        JSONObject().put("stopped", !s.process.isAlive).put("id", s.id)
            .put("graceful", graceful && !forced).put("shutdownResponse", shutdownResponseReceived)
            .put("forced", forced).put("reason", if (failure.isBlank()) JSONObject.NULL else failure)
    }

    fun stop(id: String): JSONObject {
        val s = sessions[id] ?: return JSONObject().put("stopped", false).put("reason", "not_found")
        return stopSession(s, shutdownTimeoutMs = 700, exitTimeoutMs = 600, terminateTimeoutMs = 250)
    }

    fun stopAll() {
        val targets = sessions.values.filter { it.process.isAlive }
        if (targets.isEmpty()) return
        // Stop the small bounded session set in parallel so Activity teardown does not
        // block once per language server. The shared deadline is followed by hard cleanup.
        val workers = targets.mapIndexed { index, session ->
            Thread({ runCatching { stopSession(session, 300, 250, 150) } }, "codespace-lsp-stop-$index").apply {
                isDaemon = true
                start()
            }
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1200)
        workers.forEach { worker ->
            val remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remaining > 0) runCatching { worker.join(remaining) }
        }
        targets.forEach { session ->
            if (session.process.isAlive) {
                if (session.alive.get()) session.stopRequested.compareAndSet(false, true)
                session.stopping.set(true)
                runCatching { session.stdin.close() }
                runCatching { session.process.destroyForcibly() }
            }
            session.alive.set(false)
            synchronized(session.queueLock) { session.queueLock.notifyAll() }
        }
    }

    private fun trimExitedSessions() {
        if (sessions.size < MAX_TRACKED_SESSIONS) return
        sessions.values.filter { !it.process.isAlive || !it.alive.get() }.sortedBy { it.startedAt }
            .forEach { old -> if (sessions.size >= MAX_TRACKED_SESSIONS) sessions.remove(old.id, old) }
    }

    private fun requireSession(id: String): Session {
        require(id.matches(Regex("^[a-zA-Z0-9_-]{8,48}$"))) { "Invalid language-server session ID" }
        return sessions[id] ?: throw IllegalArgumentException("Language-server session not found")
    }
}
