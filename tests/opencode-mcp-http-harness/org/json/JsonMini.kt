package org.json

internal object JsonMini {
    fun parse(source: String): Any? {
        class Parser(val s: String) {
            var i = 0
            fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
            fun value(): Any? {
                ws(); require(i < s.length) { "Unexpected end" }
                return when (s[i]) {
                    '{' -> obj()
                    '[' -> arr()
                    '"' -> str()
                    't' -> { word("true"); true }
                    'f' -> { word("false"); false }
                    'n' -> { word("null"); JSONObject.NULL }
                    else -> num()
                }
            }
            fun word(w: String) { require(s.startsWith(w, i)); i += w.length }
            fun str(): String {
                require(s[i++] == '"'); val b = StringBuilder()
                while (i < s.length) {
                    val c = s[i++]
                    if (c == '"') return b.toString()
                    if (c == '\\') {
                        require(i < s.length); val e = s[i++]
                        when (e) {
                            '"', '\\', '/' -> b.append(e)
                            'b' -> b.append('\b'); 'f' -> b.append('\u000c'); 'n' -> b.append('\n'); 'r' -> b.append('\r'); 't' -> b.append('\t')
                            'u' -> { val hex = s.substring(i, i + 4); b.append(hex.toInt(16).toChar()); i += 4 }
                            else -> error("Invalid escape")
                        }
                    } else b.append(c)
                }
                error("Unclosed string")
            }
            fun obj(): Map<String, Any?> {
                require(s[i++] == '{'); val out = linkedMapOf<String, Any?>(); ws()
                if (i < s.length && s[i] == '}') { i++; return out }
                while (true) {
                    ws(); val k = str(); ws(); require(s[i++] == ':'); out[k] = value(); ws()
                    if (s[i] == '}') { i++; return out }; require(s[i++] == ',')
                }
            }
            fun arr(): List<Any?> {
                require(s[i++] == '['); val out = mutableListOf<Any?>(); ws()
                if (i < s.length && s[i] == ']') { i++; return out }
                while (true) { out += value(); ws(); if (s[i] == ']') { i++; return out }; require(s[i++] == ',') }
            }
            fun num(): Number {
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                val n = s.substring(start, i)
                return n.toLongOrNull() ?: n.toDoubleOrNull() ?: error("Invalid number")
            }
        }
        val p = Parser(source); val result = p.value(); p.ws(); require(p.i == source.length) { "Trailing JSON" }; return result
    }

    fun stringify(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> stringify(value.map)
        is JSONArray -> stringify(value.values)
        is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") { quote(it.key.toString()) + ":" + stringify(it.value) }
        is Iterable<*> -> value.joinToString(prefix = "[", postfix = "]") { stringify(it) }
        is String -> quote(value)
        is Number, is Boolean -> value.toString()
        else -> quote(value.toString())
    }
    private fun quote(s: String): String = buildString {
        append('"'); s.forEach { c -> when (c) { '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t"); else -> if (c.code < 32) append("\\u%04x".format(c.code)) else append(c) } }; append('"')
    }
}
