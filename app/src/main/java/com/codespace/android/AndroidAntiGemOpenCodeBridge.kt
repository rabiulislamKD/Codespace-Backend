package com.codespace.android

import android.app.Activity
import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Supervisor/client for the pinned AntiGem OpenCode bridge. Loopback only; token never logged. */
internal class AndroidAntiGemOpenCodeBridge private constructor(private val context: Context) {
    companion object {
        private const val TAG = "CsAntiGemBridge"
        private const val PREFS = "codespace_antigem_opencode"
        private const val KEY_TOKEN = "bridge_token"
        private const val KEY_WORKSPACE = "bridge_workspace"
        private const val PORT = 18764
        private const val BASE = "http://127.0.0.1:$PORT"
        private const val BIN = "/data/data/com.termux/files/home/.codespace/bin/codespace_antigem_bridge"
        private const val DIR = "/data/data/com.termux/files/home/.codespace"
        private const val TOKEN_FILE = "/data/data/com.termux/files/home/.antigem_bridge/csrf_token.txt"
        private const val ASSET = "antigem-opencode/libcodespace_opencode_bridge.so"
        private const val BIN_SHA256 = "1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014"
        private const val CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"
        private const val CHUNK = 96 * 1024
        /** Upstream OpenCode emits a 15 s heartbeat; a 45 s silent stream is stale. */
        private const val SSE_READ_TIMEOUT_MS = 45_000
        @Volatile private var instance: AndroidAntiGemOpenCodeBridge? = null
        fun get(context: Context): AndroidAntiGemOpenCodeBridge =
            instance ?: synchronized(this) { instance ?: AndroidAntiGemOpenCodeBridge(context.applicationContext).also { instance = it } }
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val executor = Executors.newCachedThreadPool { r -> Thread(r, "cs-antigem-bridge").apply { isDaemon = true } }
    private val eventActive = AtomicBoolean(false)
    /** One OpenCode /event stream, many subscribed chats. Empty set means no active run. */
    private val eventSessions = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    @Volatile private var eventGeneration = 0
    @Volatile var eventListener: ((String, JSONObject) -> Unit)? = null
    /** Bounded FIFO of recently seen SSE event ids, so reconnects cannot replay a turn twice. */
    private val seenEventIds = java.util.ArrayDeque<String>()

    private val token: String get() {
        val saved = prefs.getString(KEY_TOKEN, "").orEmpty().trim()
        if (saved.length == 12 && saved.all { it in CHARS }) return saved
        val rnd = SecureRandom()
        val fresh = (0 until 12).map { CHARS[rnd.nextInt(CHARS.length)] }.joinToString("")
        prefs.edit().putString(KEY_TOKEN, fresh).apply()
        return fresh
    }
    private val authHeader: String get() = "x-ag" + token + "_9qx"
    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /** Bridge responses are JSON envelopes {ok,status,data,error}; callers need the upstream body. */
    private fun JSONObject.body(): JSONObject = optJSONObject("data") ?: JSONObject()

    fun status(): JSONObject {
        val h = request("GET", "/api/health", null, 2_000)
        val bridgeUp = h.optBoolean("ok")
        val oc = if (bridgeUp) request("GET", "/api/opencode/status", null, 5_000) else JSONObject()
        val ocBody = oc.body()
        val reachable = bridgeUp && oc.optBoolean("ok")
        return JSONObject()
            .put("available", reachable)
            .put("running", bridgeUp)
            .put("bridgeRunning", bridgeUp)
            .put("bridgeStatus", h.optInt("status", 0))
            .put("openCodeInstalled", ocBody.optBoolean("installed", false))
            .put("openCodeRunning", reachable && ocBody.optBoolean("running", false))
            .put("openCodeStarting", reachable && ocBody.optBoolean("starting", false))
            .put("eventsActive", eventActive.get())
            .put("eventSessions", eventSessions.size)
            .put("workspace", prefs.getString(KEY_WORKSPACE, "").orEmpty())
            .put("port", PORT).put("bind", "127.0.0.1")
            .put("error", when {
                !bridgeUp -> h.optString("error", "Bridge is not reachable.")
                !reachable -> oc.optString("error", "OpenCode status is unavailable.")
                else -> JSONObject.NULL
            })
    }

    /**
     * A cleared app-prefs token makes the bridge reject our framed header even though
     * /api/health is public. Recover the token the bridge itself persisted (never log it).
     */
    private fun reconcileToken() {
        val probe = request("GET", "/api/opencode/status", null, 5_000)
        if (probe.optInt("status") != 401) return
        val read = AndroidOpenCodeRuntime.execCapture(context, "cat " + shq(TOKEN_FILE) + " 2>/dev/null", 8_000)
        val candidate = read.optString("stdout").trim()
        if (candidate.length == 12 && candidate.all { it in CHARS }) {
            prefs.edit().putString(KEY_TOKEN, candidate).apply()
        }
    }

    fun start(workspace: String, activity: Activity? = null): JSONObject {
        // Every failure path returns a JSON error so the JS client can use the unchanged CLI fallback.
        try {
            if (workspace.isBlank()) return JSONObject().put("ok", false).put("error", "Missing workspace path.")
            if (request("GET", "/api/health", null, 2_000).optBoolean("ok")) {
                reconcileToken()
                val runningWorkspace = prefs.getString(KEY_WORKSPACE, "").orEmpty()
                if (runningWorkspace.isNotBlank() && runningWorkspace != workspace) {
                    if (eventSessions.isNotEmpty())
                        return JSONObject().put("ok", false)
                            .put("error", "Cannot switch workspace while agent tasks are running. Stop them first.")
                    val stopped = stop()
                    if (!stopped.optBoolean("ok"))
                        return JSONObject().put("ok", false).put("error", "Could not stop the bridge before switching workspace: " + stopped.optString("error"))
                } else if (runningWorkspace.isBlank()) {
                    prefs.edit().putString(KEY_WORKSPACE, workspace).apply()
                }
                val reused = ensureOpenCode()
                if (!reused.optBoolean("ok")) return JSONObject().put("ok", false).put("error", reused.optString("error"))
                return status().put("ok", true).put("reused", true).put("workspace", workspace)
            }
            if (!AndroidOpenCodeRuntime.termuxInstalled(context)) return JSONObject().put("ok", false).put("error", "Termux is not installed.")
            if (!AndroidOpenCodeRuntime.termuxPermissionGranted(context)) {
                activity?.let { AndroidOpenCodeRuntime.requestTermuxPermission(it) }
                return JSONObject().put("ok", false).put("error", "RUN_COMMAND permission is required.")
            }
            val staged = stageBinary()
            if (!staged.optBoolean("ok")) return JSONObject().put("ok", false).put("error", staged.optString("error"))
            val cmd = buildString {
                append("mkdir -p ").append(shq(DIR)).append(" && ")
                append("if [ -f ").append(shq(DIR + "/pid")).append(" ]; then p=$(cat ").append(shq(DIR + "/pid")).append(" 2>/dev/null||true); ")
                append("if [ -n \"\$p\" ] && kill -0 \"\$p\" 2>/dev/null; then tr '\\0' ' ' </proc/\"\$p\"/cmdline 2>/dev/null|grep -q ").append(shq("codespace_antigem_bridge")).append(" && exit 0; fi; fi; ")
                append("cd ").append(shq(workspace)).append(" 2>/dev/null||exit 78; nohup ").append(shq(BIN))
                append(" --token ").append(shq(token)).append(" --port ").append(PORT)
                append(" --bind 127.0.0.1 --no-hub --no-claude --no-codex --dir ").append(shq(workspace))
                append(" --opencode-bin ").append(shq(AndroidOpenCodeRuntime.TERMUX_OPCODE_PATH))
                append(" >").append(shq(DIR + "/bridge.log")).append(" 2>&1 & echo $! >").append(shq(DIR + "/pid"))
            }
            val launched = AndroidOpenCodeRuntime.execCapture(context, cmd, 20_000)
            if (!launched.optBoolean("ok")) return JSONObject().put("ok", false).put("error", "Termux could not start the bridge (${launched.optString("state")}).")
            val deadline = System.currentTimeMillis() + 30_000
            var health: JSONObject
            do { Thread.sleep(400); health = request("GET", "/api/health", null, 1_500) }
            while (!health.optBoolean("ok") && System.currentTimeMillis() < deadline)
            if (!health.optBoolean("ok")) {
                val tail = AndroidOpenCodeRuntime.execCapture(context, "tail -n 12 " + shq(DIR + "/bridge.log"), 10_000).optString("stdout").take(600)
                return JSONObject().put("ok", false).put("error", "Bridge did not become healthy. $tail")
            }
            val oc = ensureOpenCode()
            if (!oc.optBoolean("ok")) return JSONObject().put("ok", false).put("error", oc.optString("error"))
            prefs.edit().putString(KEY_WORKSPACE, workspace).apply()
            return status().put("ok", true).put("started", true).put("workspace", workspace)
        } catch (e: Exception) {
            return JSONObject().put("ok", false).put("error", (e.message ?: e.javaClass.simpleName).take(400))
        }
    }

    /** Verify the packaged asset locally, skip re-staging when the device already has that exact build. */
    private fun stageBinary(): JSONObject {
        val bytes = try { context.assets.open(ASSET).use { it.readBytes() } }
        catch (e: Exception) { return JSONObject().put("ok", false).put("error", "Packaged bridge binary missing: ${e.message?.take(120).orEmpty()}") }
        if (bytes.size < 1024) return JSONObject().put("ok", false).put("error", "Packaged bridge binary invalid.")
        val assetSha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (assetSha != BIN_SHA256) return JSONObject().put("ok", false).put("error", "Packaged bridge binary checksum mismatch.")
        val existing = AndroidOpenCodeRuntime.execCapture(context,
            "if [ -f " + shq(BIN) + " ]; then sha256sum " + shq(BIN) + " 2>/dev/null | cut -d' ' -f1; fi", 15_000)
        if (existing.optBoolean("ok") && existing.optString("stdout").trim() == BIN_SHA256)
            return JSONObject().put("ok", true).put("bytes", bytes.size).put("reused", true)

        val b64 = Base64.getEncoder().encodeToString(bytes)
        val staged = DIR + "/bridge.b64.p11"
        val temp = BIN + ".p11"
        if (!AndroidOpenCodeRuntime.execCapture(context,
                "mkdir -p " + shq(DIR + "/bin") + " && : >" + shq(staged) + " && rm -f " + shq(temp), 15_000).optBoolean("ok"))
            return JSONObject().put("ok", false).put("error", "Could not prepare Termux directory.")
        var i = 0
        while (i < b64.length) {
            val end = minOf(b64.length, i + CHUNK)
            val r = AndroidOpenCodeRuntime.execCapture(context, "printf '%s' " + shq(b64.substring(i, end)) + " >>" + shq(staged), 30_000)
            if (!r.optBoolean("ok")) return JSONObject().put("ok", false).put("error", "Could not stage bridge binary chunk ${i / CHUNK}.")
            i = end
        }
        val finish = AndroidOpenCodeRuntime.execCapture(context,
            "base64 -d " + shq(staged) + " >" + shq(temp) + " && chmod 0700 " + shq(temp) +
                " && [ \"\$(sha256sum " + shq(temp) + " | cut -d' ' -f1)\" = " + shq(BIN_SHA256) + " ]" +
                " && mv -f " + shq(temp) + " " + shq(BIN) + " && rm -f " + shq(staged), 60_000)
        return if (finish.optBoolean("ok")) JSONObject().put("ok", true).put("bytes", bytes.size)
        else JSONObject().put("ok", false).put("error", "Staged bridge binary failed SHA-256 verification.")
    }

    private fun ensureOpenCode(): JSONObject {
        // /api/opencode/status returns the upstream body under `data`, and uses HTTP 200 even for failures.
        val first = request("GET", "/api/opencode/status", null, 10_000)
        if (!first.optBoolean("ok")) return JSONObject().put("ok", false).put("error", first.optString("error", "OpenCode status is unavailable."))
        if (first.body().optBoolean("running")) return JSONObject().put("ok", true)
        val started = request("POST", "/api/opencode/start", JSONObject(), 45_000)
        val startedBody = started.body()
        if (!started.optBoolean("ok") || startedBody.optBoolean("success") == false)
            return JSONObject().put("ok", false).put("error", startedBody.optString("error", started.optString("error", "OpenCode did not start.")))
        val deadline = System.currentTimeMillis() + 45_000
        var cur: JSONObject
        do {
            Thread.sleep(500)
            cur = request("GET", "/api/opencode/status", null, 5_000)
        } while ((!cur.optBoolean("ok") || !cur.body().optBoolean("running")) && System.currentTimeMillis() < deadline)
        val body = cur.body()
        return if (cur.optBoolean("ok") && body.optBoolean("running")) JSONObject().put("ok", true)
        else JSONObject().put("ok", false).put("error", body.optString("error", cur.optString("error", "OpenCode server is not running.")))
    }

    /** Graceful upstream shutdown first, verified termination second, PID kill only as fallback. */
    fun stop(): JSONObject {
        stopEvents(null)
        val reachable = request("GET", "/api/health", null, 2_000).optBoolean("ok")
        if (reachable) request("POST", "/api/shutdown", JSONObject(), 5_000)
        val deadline = System.currentTimeMillis() + 5_000
        var stillUp = false
        do {
            Thread.sleep(300)
            stillUp = request("GET", "/api/health", null, 1_500).optBoolean("ok")
        } while (stillUp && System.currentTimeMillis() < deadline)
        if (stillUp) {
            val cmd = "if [ -f " + shq(DIR + "/pid") + " ]; then p=\$(cat " + shq(DIR + "/pid") + " 2>/dev/null||true); " +
                "if [ -n \"\$p\" ] && kill -0 \"\$p\" 2>/dev/null; then tr '\\0' ' ' </proc/\"\$p\"/cmdline 2>/dev/null|grep -q " + shq("codespace_antigem_bridge") + " && kill \"\$p\"; fi; fi"
            AndroidOpenCodeRuntime.execCapture(context, cmd, 15_000)
            Thread.sleep(800)
            stillUp = request("GET", "/api/health", null, 1_500).optBoolean("ok")
        }
        AndroidOpenCodeRuntime.execCapture(context, "rm -f " + shq(DIR + "/pid"), 8_000)
        if (stillUp) return JSONObject().put("ok", false).put("stopped", false).put("error", "Bridge is still reachable after stop.")
        prefs.edit().remove(KEY_WORKSPACE).apply()
        return JSONObject().put("ok", true).put("stopped", true)
    }

    /**
     * Proxied OpenCode API calls only. The pinned bridge relays /api/opencode/x/{path} to the
     * OpenCode server's /api/{path}; management endpoints (status/start/health/...) must not use
     * this method. `path` is an OpenCode path such as /session or /session/{id}/prompt.
     */
    fun call(method: String, path: String, body: JSONObject?): JSONObject {
        if (!safeOpenCodePath(path)) return JSONObject().put("ok", false).put("error", "Invalid OpenCode path")
        return request(method, "/api/opencode/x" + path, body, 75_000)
    }

    /** Prefix checks alone allow dot-segment and encoded traversal; reject both raw and decoded forms. */
    internal fun safeOpenCodePath(path: String): Boolean {
        if (!path.startsWith("/") || path.startsWith("/x/") || path.startsWith("/api/")) return false
        if (path.contains('\\') || path.any { it.isISOControl() }) return false
        val uri = runCatching { URI(path) }.getOrNull() ?: return false
        if (uri.isAbsolute || uri.fragment != null || uri.host != null) return false
        val rawPath = path.substringBefore('?')
        val decoded = runCatching { URLDecoder.decode(uri.path ?: return false, "UTF-8") }.getOrNull() ?: return false
        if (listOf(rawPath, decoded).any { part -> part.split('/').any { it == ".." || it == "." } }) return false
        return !decoded.contains('\u0000')
    }

    private fun request(method: String, path: String, body: JSONObject?, timeout: Int): JSONObject {
        var c: HttpURLConnection? = null
        try {
            c = URL(BASE + path).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = Math.min(timeout, 10_000)
            c.readTimeout = timeout
            c.setRequestProperty(authHeader, "1")
            if (body != null) {
                c.setRequestProperty("Content-Type", "application/json")
                c.doOutput = true
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.use {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            }.orEmpty()
            val data = if (text.isBlank()) JSONObject.NULL else runCatching { JSONObject(text) }.getOrElse { text }
            return JSONObject().put("ok", code in 200..299).put("status", code).put("data", data)
                .put("error", if (code in 200..299) JSONObject.NULL else text.take(600))
        } catch (e: Exception) {
            return JSONObject().put("ok", false).put("status", 0).put("error", (e.message ?: e.javaClass.simpleName).take(400))
        } finally { c?.disconnect() }
    }

    /**
     * OpenCode emits {type, properties:{sessionID,...}}. Older clients used top-level fields;
     * accept both shapes without inventing values.
     */
    internal fun normalizeEvent(raw: JSONObject): JSONObject {
        val type = raw.optString("type", "")
        if (type.isBlank()) return JSONObject()
        val props = raw.optJSONObject("properties") ?: raw.optJSONObject("data") ?: raw
        val out = JSONObject(props.toString())
        out.put("type", type)
        val rawId = raw.optString("id", "")
        if (rawId.isNotBlank() && !out.has("eventID")) out.put("eventID", rawId)
        val rawSid = raw.opt("sessionID")
        if (rawSid != null && !out.has("sessionID")) out.put("sessionID", rawSid)
        return out
    }

    /** Returns true when the event belonged to a subscribed session (or was a bridge-level event). */
    internal fun dispatchEvent(raw: JSONObject): Boolean {
        val ev = normalizeEvent(raw)
        val type = ev.optString("type", "")
        if (type.isBlank()) return false
        val sid = ev.optString("sessionID", "")
        if (sid.isNotBlank() && !eventSessions.contains(sid)) return false // never leak another chat's events
        val dedupe = sid + "|" + ev.optString("eventID", "").ifBlank {
            type + "|" + ev.optString("assistantMessageID", "") + "|" + ev.optString("ordinal", "") + "|" + ev.toString().hashCode().toString()
        }
        synchronized(seenEventIds) {
            if (seenEventIds.contains(dedupe)) return false
            seenEventIds.addLast(dedupe)
            while (seenEventIds.size > 1024) seenEventIds.removeFirst()
        }
        eventListener?.invoke(sid, ev)
        return true
    }

    /** Subscribe a chat. One shared SSE connection serves all subscribed sessions. */
    fun startEvents(sessionId: String): JSONObject {
        if (sessionId.isBlank()) return JSONObject().put("ok", false).put("error", "Missing session id")
        eventSessions.add(sessionId)
        if (eventActive.get()) return JSONObject().put("ok", true).put("active", true).put("reused", true)
        eventActive.set(true)
        val generation = ++eventGeneration
        executor.execute {
            var attempt = 0
            while (eventActive.get() && generation == eventGeneration) {
                var c: HttpURLConnection? = null
                try {
                    c = URL(BASE + "/api/opencode/x/event").openConnection() as HttpURLConnection
                    c.requestMethod = "GET"
                    c.setRequestProperty(authHeader, "1")
                    c.setRequestProperty("Accept", "text/event-stream")
                    c.connectTimeout = 10_000
                    c.readTimeout = SSE_READ_TIMEOUT_MS
                    c.inputStream.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                            val data = StringBuilder()
                            while (eventActive.get() && generation == eventGeneration) {
                                val line = reader.readLine() ?: break
                                when {
                                    line.isEmpty() -> {
                                        if (data.isNotEmpty()) {
                                            val raw = data.toString(); data.setLength(0)
                                            runCatching { JSONObject(raw) }.getOrNull()?.let { dispatchEvent(it) }
                                        }
                                    }
                                    line.startsWith("data:") -> {
                                        if (data.isNotEmpty()) data.append('\n')
                                        data.append(line.removePrefix("data:").removePrefix(" "))
                                    }
                                    // heartbeat comments (: ping) and SSE fields (id:, event:, retry:)
                                    // are never transcript text.
                                    else -> Unit
                                }
                            }
                        }
                    }
                    attempt = 0
                    eventListener?.invoke("", JSONObject().put("type", "bridge.event-stream.connected"))
                } catch (e: Exception) {
                    attempt++
                    Log.w(TAG, "event stream ended (${e.javaClass.simpleName}); reconnect ${attempt}")
                } finally { c?.disconnect() }
                if (eventActive.get() && generation == eventGeneration) {
                    eventListener?.invoke("", JSONObject().put("type", "bridge.event-stream.reconnecting").put("attempt", attempt))
                    try { Thread.sleep(minOf(400L * attempt, 5_000L)) } catch (_: InterruptedException) { break }
                }
            }
            if (generation == eventGeneration) {
                eventActive.set(false)
                eventListener?.invoke("", JSONObject().put("type", "bridge.event-stream.closed"))
            }
        }
        return JSONObject().put("ok", true).put("active", true)
    }

    /** Without a session id, stop the whole stream; with one, only unsubscribe that chat. */
    fun stopEvents(sessionId: String? = null): JSONObject {
        if (sessionId.isNullOrBlank()) eventSessions.clear() else eventSessions.remove(sessionId)
        if (eventSessions.isEmpty()) {
            eventActive.set(false)
            eventGeneration++
            return JSONObject().put("ok", true).put("active", false)
        }
        return JSONObject().put("ok", true).put("active", true).put("sessions", eventSessions.size)
    }
}
