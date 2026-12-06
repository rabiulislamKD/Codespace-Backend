package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket
import java.nio.charset.StandardCharsets

private fun request(port: Int, token: String, body: String = "{}", method: String = "POST", origin: String? = null, authorization: String = "Bearer $token", protocol: String? = null, chunked: Boolean = false, contentType: String = "application/json"): String {
    Socket("127.0.0.1", port).use { socket ->
        socket.soTimeout = 5000
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("$method /mcp HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n")
            append("Authorization: $authorization\r\n")
            append("Accept: application/json, text/event-stream\r\n")
            if (origin != null) append("Origin: $origin\r\n")
            if (method == "POST") append("Content-Type: $contentType\r\n")
            if (protocol != null) append("MCP-Protocol-Version: $protocol\r\n")
            if (chunked) append("Transfer-Encoding: chunked\r\n") else if (method == "POST") append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().write(headers.toByteArray(StandardCharsets.US_ASCII))
        if (method == "POST") {
            if (chunked) {
                val hex = bytes.size.toString(16)
                socket.getOutputStream().write(("$hex\r\n").toByteArray(StandardCharsets.US_ASCII))
                socket.getOutputStream().write(bytes)
                socket.getOutputStream().write("\r\n0\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            } else socket.getOutputStream().write(bytes)
        }
        socket.getOutputStream().flush()
        return socket.getInputStream().readBytes().toString(StandardCharsets.UTF_8)
    }
}

private fun status(response: String) = response.substringBefore("\r\n").split(' ')[1].toInt()
private fun body(response: String) = response.substringAfter("\r\n\r\n", "")

fun main() {
    val calls = mutableListOf<String>()
    val cfg = AndroidOpenCodeMcpGateway.start { req ->
        when (req.optString("action")) {
            "list" -> JSONObject().put("tools", JSONArray().put(JSONObject().put("name", "read_file").put("description", "Read one file").put("inputSchema", JSONObject().put("type", "object"))))
            "call" -> { calls += "call:${req.optString("requestId")}:${req.optString("name")}"; JSONObject().put("text", "READ_OK").put("isError", false) }
            "cancel" -> { calls += "cancel:${req.optString("requestId")}"; JSONObject().put("text", "cancelled") }
            else -> JSONObject().put("error", "unknown action")
        }
    }
    try {
        val init = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"http-harness","version":"1"}}}"""
        val initResp = request(cfg.port, cfg.token, init)
        check(status(initResp) == 200) { "initialize failed: $initResp" }
        check(body(initResp).contains("2025-11-25")) { "protocol version not negotiated" }
        println("PASS real TCP MCP initialize and legacy protocol negotiation")

        val initialized = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","method":"notifications/initialized"}""", protocol = "2025-11-25")
        check(status(initialized) == 202 && body(initialized).isEmpty()) { "initialized notification failed" }
        println("PASS notifications/initialized returns accepted with empty body")

        val list = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""", protocol = "2025-11-25", chunked = true)
        check(status(list) == 200 && body(list).contains("read_file")) { "tools/list failed: $list" }
        println("PASS real TCP chunked POST and tools/list dispatch")

        val call = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"read_file","arguments":{"path":"README.md"}}}""", protocol = "2025-11-25")
        check(status(call) == 200 && body(call).contains("READ_OK") && body(call).contains("\"isError\":false")) { "tools/call failed: $call" }
        check(calls.contains("call:3:read_file")) { "tool handler did not receive request" }
        println("PASS real TCP tools/call JSON-RPC result and handler arguments")

        val cancel = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","method":"notifications/cancelled","params":{"requestId":3}}""", protocol = "2025-11-25")
        check(status(cancel) == 202 && calls.contains("cancel:3")) { "cancellation notification not forwarded: $calls" }
        println("PASS notifications/cancelled forwarded to the CodeSpace dispatcher")

        val unauth = request(cfg.port, cfg.token, "{}", authorization = "Bearer wrong")
        check(status(unauth) == 401) { "bad bearer should be rejected" }
        println("PASS invalid bearer token rejected")

        val origin = request(cfg.port, cfg.token, "{}", origin = "https://attacker.example")
        check(status(origin) == 403) { "non-loopback Origin should be rejected" }
        println("PASS untrusted Origin rejected")

        val localOriginPing = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","id":4,"method":"ping"}""", origin = "http://127.0.0.1:41234", protocol = "2025-11-25")
        check(status(localOriginPing) == 200 && body(localOriginPing).contains("result")) { "loopback Origin should be accepted" }
        println("PASS legitimate loopback Origin accepted")

        // The endpoint is sessionless: two OpenCode processes may negotiate different supported
        // legacy versions without one process changing the protocol accepted for the other.
        val secondInit = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","id":10,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"parallel-client","version":"1"}}}""")
        check(status(secondInit) == 200 && body(secondInit).contains("2025-03-26")) { "second client's protocol negotiation failed: $secondInit" }
        val firstClientAgain = request(cfg.port, cfg.token, """{"jsonrpc":"2.0","id":11,"method":"ping"}""", protocol = "2025-11-25")
        check(status(firstClientAgain) == 200 && body(firstClientAgain).contains("result")) { "first client protocol was changed by second client: $firstClientAgain" }
        println("PASS independent protocol negotiation across simultaneous OpenCode clients")

        val futureProtocol = request(cfg.port, cfg.token, "{}", protocol = "2026-07-28")
        check(status(futureProtocol) == 400) { "unsupported stateless protocol must be rejected in legacy mode" }
        println("PASS incompatible stateless protocol rejected in legacy mode")

        val wrongContentType = request(cfg.port, cfg.token, "{}", contentType = "text/plain")
        check(status(wrongContentType) == 415) { "non-JSON content type should be rejected" }
        println("PASS unsupported content type rejected")

        val get = request(cfg.port, cfg.token, method = "GET")
        check(status(get) == 405 && get.contains("Allow: POST")) { "GET should return 405" }
        println("PASS GET clearly returns 405 with Allow: POST")
        println("12/12 live loopback HTTP protocol tests passed")
    } finally {
        AndroidOpenCodeMcpGateway.stop()
    }
}
