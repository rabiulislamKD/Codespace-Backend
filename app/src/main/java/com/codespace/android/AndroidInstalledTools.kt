package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Persistent metadata for tools installed through the explicit AI approval flow. */
object AndroidInstalledTools {
    private const val MAX_RECORDS = 300

    private fun file(toolHome: File): File {
        require(!java.nio.file.Files.isSymbolicLink(toolHome.toPath())) { "CodeSpace native tools directory cannot be a symbolic link" }
        if (!toolHome.exists()) require(toolHome.mkdirs()) { "Could not create CodeSpace native tools directory" }
        require(toolHome.isDirectory) { "CodeSpace native tools path is not a directory" }
        val target = File(toolHome, "installed-tools.json")
        require(!java.nio.file.Files.isSymbolicLink(target.toPath())) { "Installed Tools record cannot be a symbolic link" }
        return target
    }

    private fun read(toolHome: File): JSONObject {
        val f = file(toolHome)
        if (!f.isFile) return JSONObject().put("items", JSONArray()).put("history", JSONArray())
        require(f.length() <= 2L * 1024L * 1024L) { "Installed Tools database exceeds 2 MB" }
        return runCatching { JSONObject(f.readText(Charsets.UTF_8)) }
            .getOrElse { JSONObject().put("items", JSONArray()).put("history", JSONArray()) }
    }

    private fun write(toolHome: File, data: JSONObject) {
        val f = file(toolHome)
        val temp = File(f.parentFile, f.name + ".tmp")
        temp.writeText(data.toString(2) + "\n", Charsets.UTF_8)
        if (f.exists() && !f.delete()) { temp.delete(); throw IllegalStateException("Could not replace Installed Tools database") }
        if (!temp.renameTo(f)) { temp.delete(); throw IllegalStateException("Could not save Installed Tools database") }
    }

    /** Move legacy workspace metadata into the shared app-private tool home once.
     *  Actual project dependencies remain project-scoped; this file is the global inventory. */
    @Synchronized fun migrateLegacy(toolHome: File, workspaceRoot: File) {
        val target = file(toolHome)
        if (target.isFile) return
        val legacy = File(File(workspaceRoot, ".codespace-tools"), "installed-tools.json")
        if (!legacy.isFile || java.nio.file.Files.isSymbolicLink(legacy.toPath()) || legacy.length() > 2L * 1024L * 1024L) return
        val parsed = runCatching { JSONObject(legacy.readText(Charsets.UTF_8)) }.getOrNull() ?: return
        if (parsed.optJSONArray("items") == null) return
        write(toolHome, parsed)
    }

    @Synchronized fun list(toolHome: File): JSONObject = read(toolHome)

    @Synchronized fun record(toolHome: File, body: JSONObject): JSONObject {
        val name = body.optString("name", "").trim()
        val source = body.optString("source", "").trim()
        val command = body.optString("command", "").trim()
        require(name.isNotEmpty() && name.length <= 120) { "Tool name is required" }
        require(source.isNotEmpty() && source.length <= 1200) { "Tool source is required" }
        require(command.isNotEmpty() && command.length <= 4000) { "Install command is required" }
        val data = read(toolHome)
        val items = data.optJSONArray("items") ?: JSONArray()
        val id = body.optString("id", "").takeIf { it.matches(Regex("^[A-Za-z0-9_-]{8,80}$")) } ?: UUID.randomUUID().toString().replace("-", "")
        val packageRows = body.optJSONArray("packages") ?: JSONArray()
        require(packageRows.length() <= 12) { "Installed tool package record exceeds 12 direct packages" }
        val row = JSONObject().put("id", id).put("name", name).put("source", source).put("command", command)
            .put("version", body.optString("version", "Unknown").take(1000))
            .put("uninstallCommand", body.optString("uninstallCommand", "").take(4000))
            .put("updateCheckCommand", body.optString("updateCheckCommand", "").take(4000))
            .put("updateCommand", body.optString("updateCommand", "").take(4000))
            .put("cwd", body.optString("cwd", "").take(1000))
            .put("ecosystem", body.optString("ecosystem", "command").take(30))
            .put("packages", packageRows)
            .put("installedAt", System.currentTimeMillis())
            .put("updateAvailable", JSONObject.NULL)
        val next = JSONArray()
        for (i in 0 until items.length()) {
            val old = items.optJSONObject(i) ?: continue
            if (old.optString("id") != id && !old.optString("name").equals(name, true)) next.put(old)
        }
        next.put(row)
        while (next.length() > MAX_RECORDS) next.remove(0)
        data.put("items", next)
        val history = data.optJSONArray("history") ?: JSONArray()
        history.put(0, JSONObject().put("time", System.currentTimeMillis()).put("action", "installed").put("name", name).put("version", row.optString("version")))
        while (history.length() > 500) history.remove(history.length() - 1)
        data.put("history", history)
        write(toolHome, data)
        return JSONObject().put("saved", true).put("id", id).put("item", row)
    }

    @Synchronized fun updateStatus(toolHome: File, body: JSONObject): JSONObject {
        val id = body.optString("id", "")
        require(id.isNotBlank()) { "Tool record ID is required" }
        val data = read(toolHome); val items = data.optJSONArray("items") ?: JSONArray(); var found = false
        for (i in 0 until items.length()) {
            val row = items.optJSONObject(i) ?: continue
            if (row.optString("id") == id) {
                if (body.has("updateAvailable")) row.put("updateAvailable", body.opt("updateAvailable"))
                if (body.has("latestVersion")) row.put("latestVersion", body.optString("latestVersion").take(100))
                if (body.optBoolean("updated", false)) {
                    row.put("version", body.optString("latestVersion", row.optString("version")))
                    row.put("updateAvailable", false)
                    row.put("updatedAt", System.currentTimeMillis())
                }
                found = true; break
            }
        }
        require(found) { "Installed tool record not found" }
        data.put("items", items); write(toolHome, data)
        return JSONObject().put("updated", true)
    }

    @Synchronized fun remove(toolHome: File, body: JSONObject): JSONObject {
        val id = body.optString("id", "")
        require(id.isNotBlank()) { "Tool record ID is required" }
        val data = read(toolHome); val items = data.optJSONArray("items") ?: JSONArray(); val next = JSONArray(); var removed = false; var name = ""
        for (i in 0 until items.length()) {
            val row = items.optJSONObject(i) ?: continue
            if (row.optString("id") == id) { removed = true; name = row.optString("name") } else next.put(row)
        }
        require(removed) { "Installed tool record not found" }
        data.put("items", next)
        val history = data.optJSONArray("history") ?: JSONArray()
        history.put(0, JSONObject().put("time", System.currentTimeMillis()).put("action", "uninstalled").put("name", name))
        while (history.length() > 500) history.remove(history.length() - 1)
        data.put("history", history); write(toolHome, data)
        return JSONObject().put("removed", true).put("name", name)
    }
}
