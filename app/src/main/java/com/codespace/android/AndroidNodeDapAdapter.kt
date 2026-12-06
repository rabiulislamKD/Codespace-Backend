package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/** Bounded DAP-shaped adapter over the local Node Inspector CDP session. */
internal object AndroidNodeDapAdapter {
    private data class Frame(val id: Int, val callFrameId: String, val raw: JSONObject)
    private data class Session(
        val id: String,
        val port: Int,
        val events: LinkedBlockingQueue<JSONObject> = LinkedBlockingQueue(500),
        val frames: MutableList<Frame> = mutableListOf(),
        val variables: ConcurrentHashMap<Int, String> = ConcurrentHashMap(),
        val breakpoints: ConcurrentHashMap<String, MutableList<String>> = ConcurrentHashMap(),
        val scripts: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
        val dapBreakpointIds: ConcurrentHashMap<Int, String> = ConcurrentHashMap(),
        val nextBreakpoint: AtomicInteger = AtomicInteger(1),
        val refs: AtomicInteger = AtomicInteger(1),
        @Volatile var stopped: Boolean = false,
        @Volatile var nextFrame: Int = 1
    )
    private val sessions = ConcurrentHashMap<String, Session>()

    fun initialize(): JSONObject = JSONObject().put("supportsConfigurationDoneRequest", true)
        .put("supportsEvaluateForHovers", true).put("supportsConditionalBreakpoints", true)
        .put("supportsTerminateRequest", false).put("supportsLoadedSourcesRequest", true)
        .put("supportsSetVariable", false).put("supportsStepBack", false)
        .put("supportsRestartRequest", false).put("supportsFunctionBreakpoints", false)

    fun attach(idRaw: String, port: Int): JSONObject {
        val id = idRaw.trim()
        require(id.matches(Regex("^[A-Za-z0-9_-]{1,48}$"))) { "Invalid DAP session ID" }
        disconnect(id)
        AndroidNodeInspector.connect(id, port)
        val s = Session(id, port)
        sessions[id] = s
        try {
            AndroidNodeInspector.request(id, "Runtime.enable")
            AndroidNodeInspector.request(id, "Debugger.enable")
            s.events.offer(JSONObject().put("type", "event").put("event", "initialized").put("body", JSONObject()))
            return JSONObject().put("attached", true).put("id", id).put("port", port).put("capabilities", initialize())
        } catch (e: Exception) {
            sessions.remove(id)
            AndroidNodeInspector.disconnect(id)
            throw e
        }
    }

    fun request(id: String, seq: Int, command: String, args: JSONObject = JSONObject()): JSONObject {
        val s = sessions[id] ?: throw IllegalArgumentException("DAP session is not attached")
        require(command.length in 1..64) { "Invalid DAP command" }
        val body = try { when (command) {
            "initialize" -> initialize()
            "configurationDone" -> { cdp(id, "Runtime.runIfWaitingForDebugger"); JSONObject() }
            "threads" -> JSONObject().put("threads", JSONArray().put(JSONObject().put("id", 1).put("name", "Node.js main thread")))
            "stackTrace" -> stackTrace(s, args)
            "scopes" -> scopes(s, args)
            "variables" -> variables(s, args)
            "continue" -> { cdp(id, "Debugger.resume"); JSONObject().put("allThreadsContinued", true) }
            "next" -> { cdp(id, "Debugger.stepOver"); JSONObject() }
            "stepIn" -> { cdp(id, "Debugger.stepInto"); JSONObject() }
            "stepOut" -> { cdp(id, "Debugger.stepOut"); JSONObject() }
            "pause" -> { cdp(id, "Debugger.pause"); JSONObject() }
            "evaluate" -> evaluate(s, args)
            "setBreakpoints" -> setBreakpoints(s, args)
            "loadedSources" -> JSONObject().put("sources", JSONArray().also { rows -> s.scripts.forEach { (url, path) -> rows.put(JSONObject().put("name", path.substringAfterLast('/').ifBlank { url }).put("path", path)) } })
            "disconnect" -> { runCatching { cdp(id, "Debugger.resume") }; disconnect(id); JSONObject() }
            "exceptionInfo" -> JSONObject().put("exceptionId", "NodeException").put("description", "See stopped event and Node Inspector output").put("breakMode", "unhandled")
            else -> throw UnsupportedOperationException("DAP command '$command' is not supported by the Node adapter")
        } } catch (e: Exception) {
            return JSONObject().put("seq", seq).put("type", "response").put("request_seq", seq)
                .put("command", command).put("success", false).put("message", (e.message ?: "DAP request failed").take(1000))
        }
        return JSONObject().put("seq", seq).put("type", "response").put("request_seq", seq)
            .put("command", command).put("success", true).put("body", body)
    }

    private fun cdp(id: String, method: String, params: JSONObject = JSONObject()) = AndroidNodeInspector.request(id, method, params).optJSONObject("result") ?: JSONObject()

    private fun stackTrace(s: Session, args: JSONObject): JSONObject {
        val limit = args.optInt("levels", 50).coerceIn(1, 100)
        val start = args.optInt("startFrame", 0).coerceAtLeast(0)
        synchronized(s.frames) {
            val rows = JSONArray()
            s.frames.drop(start).take(limit).forEach { f ->
                val loc = f.raw.optJSONObject("location") ?: JSONObject()
                val rawUrl = f.raw.optString("url", "")
                val sourcePath = runCatching { val uri = java.net.URI(rawUrl); if (uri.scheme == "file") uri.path ?: rawUrl else rawUrl }.getOrDefault(rawUrl)
                val source = JSONObject().put("name", sourcePath.substringAfterLast('/').ifBlank { "<anonymous>" })
                    .put("path", sourcePath)
                val line = loc.optInt("lineNumber", 0) + 1
                rows.put(JSONObject().put("id", f.id).put("name", f.raw.optString("functionName", "(anonymous)").ifBlank { "(anonymous)" })
                    .put("line", line).put("column", loc.optInt("columnNumber", 0) + 1).put("source", source))
            }
            return JSONObject().put("stackFrames", rows).put("totalFrames", s.frames.size)
        }
    }

    private fun scopes(s: Session, args: JSONObject): JSONObject {
        val frameId = args.optInt("frameId", -1)
        val frame = synchronized(s.frames) { s.frames.firstOrNull { it.id == frameId } } ?: throw IllegalArgumentException("Unknown stack frame")
        val chain = frame.raw.optJSONArray("scopeChain") ?: JSONArray()
        val rows = JSONArray()
        for (i in 0 until chain.length()) {
            val scope = chain.optJSONObject(i) ?: continue
            val objectId = scope.optJSONObject("object")?.optString("objectId", "") ?: ""
            if (objectId.isBlank()) continue
            val ref = s.refs.getAndIncrement(); s.variables[ref] = objectId
            rows.put(JSONObject().put("name", scope.optString("type", "local").replaceFirstChar { it.uppercase() })
                .put("variablesReference", ref).put("expensive", false))
        }
        return JSONObject().put("scopes", rows)
    }

    private fun variables(s: Session, args: JSONObject): JSONObject {
        val ref = args.optInt("variablesReference", 0)
        val objectId = s.variables[ref] ?: throw IllegalArgumentException("Unknown variables reference")
        val result = cdp(s.id, "Runtime.getProperties", JSONObject().put("objectId", objectId).put("ownProperties", true).put("accessorPropertiesOnly", false).put("generatePreview", true))
        val props = result.optJSONArray("result") ?: JSONArray(); val rows = JSONArray()
        for (i in 0 until props.length()) {
            val p = props.optJSONObject(i) ?: continue
            val name = p.optString("name", ""); val value = p.optJSONObject("value") ?: p.optJSONObject("get") ?: JSONObject()
            val type = value.optString("type", "undefined")
            val display = when (type) {
                "object" -> if (value.optString("subtype") == "null") "null" else value.optString("description", "Object")
                "function" -> value.optString("description", "function")
                else -> value.optString("value", value.optString("description", "undefined")).toString()
            }
            val child = value.optString("objectId", "")
            val childRef = if (child.isNotBlank()) s.refs.getAndIncrement().also { s.variables[it] = child } else 0
            rows.put(JSONObject().put("name", name).put("value", display.take(4000)).put("type", type).put("variablesReference", childRef))
        }
        return JSONObject().put("variables", rows)
    }

    private fun evaluate(s: Session, args: JSONObject): JSONObject {
        val expression = args.optString("expression", "")
        require(expression.isNotBlank() && expression.length <= 16_000) { "Evaluation expression must be 1–16 KB" }
        val frameId = args.optInt("frameId", -1)
        val frame = synchronized(s.frames) { s.frames.firstOrNull { it.id == frameId } }
        val params = JSONObject().put("expression", expression).put("returnByValue", false).put("generatePreview", true)
        val result = if (frame != null) cdp(s.id, "Debugger.evaluateOnCallFrame", params.put("callFrameId", frame.callFrameId))
            else cdp(s.id, "Runtime.evaluate", params)
        val remote = result.optJSONObject("result") ?: result
        val type = remote.optString("type", "undefined")
        val objectId = remote.optString("objectId", "")
        val ref = if (objectId.isNotBlank()) s.refs.getAndIncrement().also { s.variables[it] = objectId } else 0
        val display = remote.optString("value", remote.optString("description", "undefined")).toString()
        return JSONObject().put("result", display.take(8000)).put("type", type).put("variablesReference", ref)
    }

    private fun setBreakpoints(s: Session, args: JSONObject): JSONObject {
        val source = args.optJSONObject("source") ?: JSONObject()
        val path = source.optString("path", "")
        require(path.isNotBlank() && path.length <= 2048) { "Breakpoint source path is required" }
        val old = s.breakpoints.remove(path) ?: mutableListOf()
        old.forEach { runCatching { cdp(s.id, "Debugger.removeBreakpoint", JSONObject().put("breakpointId", it)) } }
        val requested = args.optJSONArray("breakpoints") ?: JSONArray(); val out = JSONArray(); val ids = mutableListOf<String>()
        for (i in 0 until requested.length()) {
            val bp = requested.optJSONObject(i) ?: continue
            val line = (bp.optInt("line", 1) - 1).coerceAtLeast(0)
            val nodeUrl = if (path.startsWith("file://", true)) path else java.net.URI("file", "", java.io.File(path).absoluteFile.absolutePath, null).toASCIIString()
            val params = JSONObject().put("url", nodeUrl).put("lineNumber", line)
            val condition = bp.optString("condition", ""); if (condition.isNotBlank()) params.put("condition", condition.take(2000))
            val result = cdp(s.id, "Debugger.setBreakpointByUrl", params)
            val breakpointId = result.optString("breakpointId", "")
            val dapId = if (breakpointId.isNotBlank()) s.nextBreakpoint.getAndIncrement() else 0
            if (breakpointId.isNotBlank()) { ids.add(breakpointId); s.dapBreakpointIds[dapId] = breakpointId }
            val locations = result.optJSONArray("locations")
            val actualLine = locations?.optJSONObject(0)?.optInt("lineNumber", line)?.plus(1) ?: line + 1
            out.put(JSONObject().put("verified", breakpointId.isNotBlank()).put("line", actualLine).put("id", if (dapId > 0) dapId else JSONObject.NULL))
        }
        s.breakpoints[path] = ids
        return JSONObject().put("breakpoints", out)
    }

    fun events(id: String, limit: Int = 100): JSONObject {
        val s = sessions[id] ?: throw IllegalArgumentException("DAP session is not attached")
        val cdpEvents = AndroidNodeInspector.events(id, limit.coerceIn(1, 200)).optJSONArray("events") ?: JSONArray()
        for (i in 0 until cdpEvents.length()) mapEvent(s, cdpEvents.optJSONObject(i) ?: continue)
        val out = JSONArray(); repeat(limit.coerceIn(1, 200)) { val e = s.events.poll() ?: return@repeat; out.put(e) }
        return JSONObject().put("id", id).put("events", out).put("count", out.length())
    }

    private fun mapEvent(s: Session, event: JSONObject) {
        when (event.optString("method")) {
            "Debugger.paused" -> {
                val params = event.optJSONObject("params") ?: JSONObject(); val frames = params.optJSONArray("callFrames") ?: JSONArray()
                synchronized(s.frames) {
                    s.frames.clear(); s.nextFrame = 1
                    for (i in 0 until frames.length()) {
                        val f = frames.optJSONObject(i) ?: continue
                        s.frames.add(Frame(s.nextFrame++, f.optString("callFrameId"), f))
                    }
                }
                s.stopped = true
                val rawReason = params.optString("reason", "other")
                val dapReason = when (rawReason.lowercase()) { "exception" -> "exception"; "step" -> "step"; "breakpoint" -> "breakpoint"; "entry" -> "entry"; "pause", "other" -> "pause"; else -> "pause" }
                val hitIds = JSONArray(); val rawHits = params.optJSONArray("hitBreakpoints") ?: JSONArray()
                for (i in 0 until rawHits.length()) {
                    val cdpId = rawHits.optString(i, "")
                    val dapId = s.dapBreakpointIds.entries.firstOrNull { it.value == cdpId }?.key
                    if (dapId != null) hitIds.put(dapId)
                }
                s.events.offer(JSONObject().put("type", "event").put("event", "stopped")
                    .put("body", JSONObject().put("reason", dapReason).put("threadId", 1).put("allThreadsStopped", true)
                        .put("description", rawReason).put("hitBreakpointIds", hitIds)))
            }
            "Debugger.resumed" -> { s.stopped = false; s.events.offer(JSONObject().put("type", "event").put("event", "continued").put("body", JSONObject().put("threadId", 1).put("allThreadsContinued", true))) }
            "Runtime.exceptionThrown" -> s.events.offer(JSONObject().put("type", "event").put("event", "output").put("body", JSONObject().put("category", "stderr").put("output", event.optJSONObject("params")?.optJSONObject("exceptionDetails")?.optString("text", "Node exception") ?: "Node exception")))
            "Debugger.scriptParsed" -> {
                val p = event.optJSONObject("params") ?: JSONObject(); val url = p.optString("url", "")
                if (url.isNotBlank()) {
                    val path = runCatching { val uri = java.net.URI(url); if (uri.scheme == "file") uri.path ?: url else url }.getOrDefault(url)
                    s.scripts[url] = path
                    s.events.offer(JSONObject().put("type", "event").put("event", "loadedSource").put("body", JSONObject().put("reason", "new").put("source", JSONObject().put("name", path.substringAfterLast('/')).put("path", path))))
                }
            }
        }
    }

    fun disconnect(id: String): JSONObject {
        val s = sessions.remove(id) ?: return JSONObject().put("disconnected", false).put("id", id)
        s.breakpoints.values.flatten().forEach { runCatching { cdp(id, "Debugger.removeBreakpoint", JSONObject().put("breakpointId", it)) } }
        s.dapBreakpointIds.clear()
        AndroidNodeInspector.disconnect(id)
        return JSONObject().put("disconnected", true).put("id", id)
    }

    fun clear() { sessions.keys.toList().forEach { disconnect(it) } }
}
