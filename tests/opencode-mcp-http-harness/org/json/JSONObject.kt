package org.json
class JSONObject {
    internal val map: MutableMap<String, Any?> = linkedMapOf()
    constructor()
    constructor(source: String) { val parsed = JsonMini.parse(source); require(parsed is Map<*, *>); parsed.forEach { (k,v) -> map[k.toString()] = v } }
    fun put(name: String, value: Any?): JSONObject { map[name] = value; return this }
    fun optString(name: String, fallback: String = ""): String = when (val v = map[name]) { null, NULL -> fallback; is String -> v; else -> v.toString() }
    fun opt(name: String): Any? = map[name]
    fun optJSONObject(name: String): JSONObject? = (map[name] as? JSONObject) ?: (map[name] as? Map<*, *>)?.let { m -> JSONObject().also { o -> m.forEach { (k,v) -> o.put(k.toString(),v) } } }
    fun optBoolean(name: String, fallback: Boolean = false): Boolean = map[name] as? Boolean ?: fallback
    fun has(name: String): Boolean = map.containsKey(name)
    override fun toString(): String = JsonMini.stringify(this)
    companion object { @JvmField val NULL: Any = object { override fun toString() = "null" } }
}
