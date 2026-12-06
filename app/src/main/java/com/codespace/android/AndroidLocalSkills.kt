package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream
import java.io.FileInputStream

/** Safe, file-based subset of CodeSpace Agent Server skills for Android Local. */
internal object AndroidLocalSkills {
    private val validName = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private const val MAX_FILE = 1_000_000L

    private fun roots(userRoot: File, projectRoot: File) = listOf("user" to userRoot, "project" to projectRoot)
    private fun skillDir(root: File, name: String): File {
        require(validName.matches(name)) { "Invalid skill name" }
        val base = root.canonicalFile
        val dir = File(base, name).canonicalFile
        require(dir.path.startsWith(base.path + File.separator)) { "Skill path escapes its root" }
        return dir
    }
    private fun frontmatter(text: String): Map<String, String> {
        if (!text.startsWith("---\n") && !text.startsWith("---\r\n")) return emptyMap()
        val end = text.indexOf("\n---", 4)
        if (end < 0 || end > 16_000) return emptyMap()
        return text.substring(4, end).lineSequence().mapNotNull { line ->
            val i = line.indexOf(':'); if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim().trim('"', '\'')
        }.toMap()
    }
    fun list(userRoot: File, projectRoot: File): JSONObject {
        val rows = JSONArray(); val names = linkedSetOf<String>()
        roots(userRoot, projectRoot).forEach { (scope, root) ->
            root.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { dir ->
                val md = File(dir, "SKILL.md")
                if (validName.matches(dir.name) && md.isFile && md.length() <= MAX_FILE && names.add("$scope:${dir.name}")) {
                    val fm = runCatching { frontmatter(md.readText(Charsets.UTF_8)) }.getOrDefault(emptyMap())
                    rows.put(JSONObject().put("name", dir.name).put("description", fm["description"] ?: "").put("scope", scope).put("dir", dir.absolutePath))
                }
            }
        }
        return JSONObject().put("skills", rows).put("count", rows.length())
    }
    fun get(userRoot: File, projectRoot: File, name: String, file: String = ""): JSONObject {
        require(validName.matches(name)) { "Invalid skill name" }
        val found = roots(userRoot, projectRoot).mapNotNull { (scope, root) ->
            val dir = skillDir(root, name); if (File(dir, "SKILL.md").isFile) Triple(scope, root, dir) else null
        }.firstOrNull() ?: throw IllegalArgumentException("Skill not found: $name")
        val (scope, _, dir) = found
        val rel = file.ifBlank { "SKILL.md" }
        val target = File(dir, rel).canonicalFile
        require(target.path.startsWith(dir.canonicalPath + File.separator) || target == dir.canonicalFile) { "Skill file path escapes its directory" }
        require(target.isFile && target.length() <= MAX_FILE) { "Skill file is missing or exceeds 1 MB" }
        val files = JSONArray(); dir.walkTopDown().filter { it.isFile }.take(60).forEach { f -> files.put(f.relativeTo(dir).invariantSeparatorsPath) } 
        return JSONObject().put("name", name).put("scope", scope).put("dir", dir.absolutePath).put("file", rel).put("content", target.readText(Charsets.UTF_8)).put("files", files)
    }
    fun install(userRoot: File, projectRoot: File, nameRaw: String, contentRaw: String, sourceRaw: String, scope: String): JSONObject {
        require(scope == "user" || scope == "project") { "Scope must be user or project" }
        val root = if (scope == "project") projectRoot else userRoot
        val source = sourceRaw.trim()
        var name = nameRaw.trim()
        var content = contentRaw
        if (content.isBlank() && source.isNotBlank()) {
            var normalized = source
            if (Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(normalized)) normalized = "https://github.com/$normalized"
            if (normalized.startsWith("https://github.com/") && !normalized.contains("/blob/")) {
                val match = Regex("^https://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?/?$").matchEntire(normalized)
                    ?: throw IllegalArgumentException("Unsupported GitHub repository URL")
                val owner = match.groupValues[1]; val repo = match.groupValues[2]
                return installRepository(root, owner, repo, name)
            }
            if (normalized.startsWith("https://github.com/") && normalized.contains("/blob/")) normalized = normalized.replace("https://github.com/", "https://raw.githubusercontent.com/").replace("/blob/", "/")
            require(normalized.startsWith("https://raw.githubusercontent.com/") || normalized.startsWith("https://gist.githubusercontent.com/")) { "Skill source must be an HTTPS raw Markdown URL, GitHub repository, or pasted content" }
            val conn = URL(normalized).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 12000; conn.readTimeout = 20000; conn.instanceFollowRedirects = false
                require(conn.responseCode in 200..299) { "Skill download failed with HTTP ${conn.responseCode}" }
                val type = conn.contentType.orEmpty()
                require(type.contains("text/") || type.contains("markdown") || type.isBlank()) { "Skill source is not a text document" }
                require(conn.contentLengthLong == -1L || conn.contentLengthLong <= MAX_FILE) { "Skill is larger than 1 MB" }
                content = conn.inputStream.use { input -> val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); var n: Int; while (input.read(b).also { n = it } > 0) { require(out.size() + n <= MAX_FILE) { "Skill is larger than 1 MB" }; out.write(b, 0, n) }; String(out.toByteArray(), StandardCharsets.UTF_8) }
            } finally { conn.disconnect() }
        }
        require(content.isNotBlank() && content.toByteArray(StandardCharsets.UTF_8).size <= MAX_FILE) { "Skill content must be between 1 byte and 1 MB" }
        val fm = frontmatter(content)
        if (name.isBlank()) name = (fm["name"] ?: source.substringAfterLast('/').substringBefore('?').removeSuffix(".md")).replace(Regex("[^A-Za-z0-9._-]"), "-")
        require(validName.matches(name)) { "Skill names may only use letters, numbers, dot, dash and underscore" }
        if (!content.startsWith("---\n") && !content.startsWith("---\r\n")) content = "---\nname: $name\ndescription: $name\n---\n\n$content"
        val dir = skillDir(root, name); dir.mkdirs()
        val target = File(dir, "SKILL.md"); val temp = File(dir, "SKILL.md.tmp")
        temp.writeText(content, Charsets.UTF_8); if (target.exists()) target.delete(); require(temp.renameTo(target)) { "Could not atomically save skill" }
        return JSONObject().put("installed", JSONArray().put(name)).put("scope", scope).put("path", target.absolutePath)
    }
    private fun installRepository(targetRoot: File, owner: String, repo: String, onlyName: String): JSONObject {
        val temp = File.createTempFile("codespace-skill-", ".tmp").apply { delete(); mkdirs() }
        val extracted = File(temp, "repo").apply { mkdirs() }
        try {
            var downloaded = false
            for (branch in listOf("main", "master")) {
                val url = URL("https://codeload.github.com/$owner/$repo/zip/refs/heads/$branch")
                val c = url.openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 12000; c.readTimeout = 30000; c.instanceFollowRedirects = false
                    if (c.responseCode !in 200..299) continue
                    val archive = File(temp, "source.zip")
                    c.inputStream.use { input -> archive.outputStream().use { out -> val buffer = ByteArray(64 * 1024); var total = 0L; var n: Int; while (input.read(buffer).also { n = it } > 0) { total += n; require(total <= 100L * 1024L * 1024L) { "Skill repository archive exceeds 100 MB" }; out.write(buffer, 0, n) } } }
                    downloaded = true; break
                } finally { c.disconnect() }
            }
            require(downloaded) { "Could not download GitHub repository default branch (main/master)" }
            var entries = 0; var total = 0L
            ZipInputStream(FileInputStream(File(temp, "source.zip"))).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break; entries++
                    require(entries <= 20_000) { "Skill repository contains too many files" }
                    val raw = entry.name.replace('\\', '/')
                    require(raw.isNotBlank() && !raw.startsWith('/') && !raw.split('/').any { it == ".." || it.isBlank() }) { "Unsafe path in skill repository archive" }
                    val destination = File(extracted, raw).canonicalFile
                    require(destination.path.startsWith(extracted.canonicalPath + File.separator)) { "Unsafe archive destination" }
                    if (entry.isDirectory) destination.mkdirs() else {
                        destination.parentFile?.mkdirs(); destination.outputStream().use { out -> val buffer = ByteArray(16 * 1024); var fileBytes = 0L; var n: Int; while (zip.read(buffer).also { n = it } > 0) { fileBytes += n; total += n; require(fileBytes <= 20L * 1024L * 1024L && total <= 200L * 1024L * 1024L) { "Skill repository extracted size exceeds limits" }; out.write(buffer, 0, n) } }
                    }
                    zip.closeEntry()
                }
            }
            val found = extracted.walkTopDown().maxDepth(5).filter { it.isDirectory && File(it, "SKILL.md").isFile }.take(30).toList()
            val installed = JSONArray()
            for (dir in found) {
                val skillName = if (dir == extracted) repo else dir.name
                if (!validName.matches(skillName) || (onlyName.isNotBlank() && onlyName != skillName)) continue
                val target = skillDir(targetRoot, skillName); target.deleteRecursively(); target.mkdirs()
                dir.walkTopDown().filter { it.isFile }.forEach { file ->
                    val rel = file.relativeTo(dir).invariantSeparatorsPath; val out = File(target, rel).canonicalFile
                    require(out.path.startsWith(target.canonicalPath + File.separator) && file.length() <= 20L * 1024L * 1024L) { "Invalid skill repository file" }
                    out.parentFile?.mkdirs(); file.copyTo(out, overwrite = true)
                }
                installed.put(skillName)
            }
            require(installed.length() > 0) { "No valid SKILL.md file was found in the GitHub repository" }
            return JSONObject().put("installed", installed).put("via", "github-zip")
        } finally { temp.deleteRecursively() }
    }

    fun remove(userRoot: File, projectRoot: File, name: String): JSONObject {
        require(validName.matches(name)) { "Invalid skill name" }
        val pair = roots(userRoot, projectRoot).firstOrNull { (_, root) -> File(skillDir(root, name), "SKILL.md").isFile }
            ?: throw IllegalArgumentException("Skill not found: $name")
        val dir = skillDir(pair.second, name); require(dir.deleteRecursively()) { "Could not remove skill" }
        return JSONObject().put("removed", name).put("scope", pair.first)
    }
}
