package org.json
class JSONArray {
    internal val values = mutableListOf<Any?>()
    constructor()
    fun put(value: Any?): JSONArray { values += value; return this }
    override fun toString(): String = JsonMini.stringify(this)
}
