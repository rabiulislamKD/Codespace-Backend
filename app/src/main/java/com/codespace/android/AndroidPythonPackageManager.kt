package com.codespace.android

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Bounded PyPI installer for pure-Python universal wheels.
 * It resolves ordinary PEP 440 version constraints and transitive Requires-Dist
 * dependencies, but deliberately does not execute build/install hooks or install
 * native extensions. This is not a replacement for the full pip resolver.
 */
object AndroidPythonPackageManager {
    private const val API = "https://pypi.org/pypi/"
    private const val MAX_JSON = 4L * 1024L * 1024L
    private const val MAX_WHEEL = 20L * 1024L * 1024L
    private const val MAX_EXPANDED = 48L * 1024L * 1024L
    private const val MAX_FILE = 5L * 1024L * 1024L
    private const val MAX_FILES = 4000
    private const val MAX_TOTAL = 120L * 1024L * 1024L
    private const val MAX_DEPENDENCIES = 64
    private const val MAX_DEPTH = 8
    private const val MAX_RESOLVED = 64
    // Chaquopy 17.2.0 retains the CPython 3.13.16 runtime introduced in 17.1.0.
    private val TARGET_PYTHON = PyVersion(listOf(3L, 13L, 16L))
    private val namePattern = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$")

    private data class PyVersion(val parts: List<Long>) : Comparable<PyVersion> {
        override fun compareTo(other: PyVersion): Int {
            val length = maxOf(parts.size, other.parts.size)
            for (i in 0 until length) {
                val a = parts.getOrElse(i) { 0L }
                val b = other.parts.getOrElse(i) { 0L }
                if (a != b) return a.compareTo(b)
            }
            return 0
        }
        override fun toString() = parts.joinToString(".")
    }

    private data class Requirement(val name: String, val specifier: String)
    private data class InstallChange(val installed: File, val backups: List<Pair<File, File>>)

    private fun normalized(name: String) = name.lowercase(Locale.ROOT).replace(Regex("[-_.]+"), "-")
    private fun encoded(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun readBounded(input: java.io.InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= limit) { "PyPI response exceeded its size limit" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun get(url: String, limit: Long): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 60000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json, application/octet-stream")
        connection.setRequestProperty("User-Agent", "CodeSpace-Android/3.18.4")
        try {
            val code = connection.responseCode
            require(code in 200..299) { "PyPI request failed with HTTP $code" }
            return connection.inputStream.use { readBounded(it, limit) }
        } finally {
            connection.disconnect()
        }
    }

    @Synchronized
    fun list(root: File): JSONObject {
        val base = packageRoot(root)
        val rows = JSONArray()
        base.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name }?.forEach { dir ->
            val meta = File(dir, "codespace-package.json")
            if (meta.isFile) try { rows.put(JSONObject(meta.readText(Charsets.UTF_8))) } catch (_: Exception) { }
        }
        return JSONObject().put("packages", rows).put("count", rows.length()).put("sitePackages", base.absolutePath)
            .put("supportedWheel", "py3-none-any").put("dependencyResolution", "bounded-pep440-stable-subset")
    }

    @Synchronized
    fun install(root: File, rawSpecs: List<String>): JSONObject {
        require(rawSpecs.isNotEmpty() && rawSpecs.size <= 8) { "Install between 1 and 8 Python packages at a time" }
        val results = JSONArray()
        val failed = JSONArray()
        rawSpecs.forEach { raw ->
            val changes = mutableListOf<InstallChange>()
            try {
                val resolved = linkedMapOf<String, PyVersion>()
                results.put(installOne(root, parseRequirement(raw), 0, linkedSetOf(), resolved, changes))
                // The full dependency tree is now active; remove backups only after commit.
                changes.forEach { change -> change.backups.forEach { (_, backup) -> backup.deleteRecursively() } }
            } catch (e: Exception) {
                // Roll back package additions/upgrades in reverse dependency order.
                changes.asReversed().forEach { change ->
                    runCatching { if (change.installed.exists()) change.installed.deleteRecursively() }
                    change.backups.asReversed().forEach { (original, backup) -> runCatching { if (backup.exists()) backup.renameTo(original) } }
                }
                failed.put(JSONObject().put("spec", raw.take(140)).put("error", (e.message ?: "Install failed").take(700)))
            }
        }
        return JSONObject().put("installed", results).put("failed", failed).put("count", results.length())
            .put("message", "Dependencies are resolved with bounded PEP 440 constraints. Only verified py3-none-any wheels are installed; extras, unsupported markers and native/build dependencies are not installed.")
    }

    private fun installOne(
        root: File,
        requirement: Requirement,
        depth: Int,
        active: MutableSet<String>,
        resolved: MutableMap<String, PyVersion>,
        changes: MutableList<InstallChange>
    ): JSONObject {
        require(depth <= MAX_DEPTH) { "Python dependency nesting exceeds $MAX_DEPTH levels" }
        val name = requirement.name
        val key = normalized(name)
        // Reuse a version already selected in this dependency tree when it
        // satisfies the new constraint. Do not compare against PyPI's newest
        // candidate here: doing so would reject compatible shared dependencies
        // merely because an even newer release exists.
        val prior = resolved[key]
        if (prior != null) {
            require(satisfies(prior, requirement.specifier)) {
                "Dependency conflict for $name: selected ${prior}, but ${requirement.specifier.ifBlank { "latest" }} does not accept that version"
            }
            return JSONObject().put("name", name).put("version", prior.toString()).put("reused", true)
        }
        val projectMetadata = JSONObject(String(get(API + encoded(name) + "/json", MAX_JSON), Charsets.UTF_8))
        val versionText = selectVersion(projectMetadata, requirement.specifier)
        val version = parseVersion(versionText) ?: throw IllegalArgumentException("Unsupported PyPI version format: $versionText")
        require(resolved.size < MAX_RESOLVED) { "Python dependency tree exceeds $MAX_RESOLVED packages" }
        val activeKey = "$key@${version}"
        if (activeKey in active) return JSONObject().put("name", name).put("version", version.toString()).put("cycle", true)

        val versionMetadata = if (projectMetadata.optJSONObject("info")?.optString("version") == versionText) projectMetadata
            else JSONObject(String(get(API + encoded(name) + "/" + encoded(versionText) + "/json", MAX_JSON), Charsets.UTF_8))
        val urls = versionMetadata.optJSONArray("urls") ?: JSONArray()
        var wheel: JSONObject? = null
        for (i in 0 until urls.length()) {
            val row = urls.optJSONObject(i) ?: continue
            val requiresPython = row.optString("requires_python", "").ifBlank {
                versionMetadata.optJSONObject("info")?.optString("requires_python", "").orEmpty()
            }
            if (row.optString("packagetype") == "bdist_wheel" && row.optString("filename").lowercase(Locale.ROOT).endsWith("-py3-none-any.whl") && !row.optBoolean("yanked", false) && row.optLong("size", -1L) in 1..MAX_WHEEL && supportsTargetPython(requiresPython)) {
                wheel = row
                break
            }
        }
        val selectedWheel = wheel ?: throw IllegalArgumentException("No universal py3-none-any wheel exists for $name==$versionText. Source and native wheels are not installed.")
        val size = selectedWheel.optLong("size", -1L)
        require(size in 1..MAX_WHEEL) { "Wheel size is missing or exceeds the 20 MB limit" }
        val wheelUrl = selectedWheel.optString("url", "")
        val parsedUrl = URL(wheelUrl)
        require(parsedUrl.protocol == "https" && parsedUrl.host == "files.pythonhosted.org") { "Wheel URL is not on the official PyPI file host" }
        val bytes = get(wheelUrl, MAX_WHEEL)
        require(bytes.size.toLong() == size) { "Downloaded wheel size does not match PyPI metadata" }
        val expected = selectedWheel.optJSONObject("digests")?.optString("sha256", "") ?: ""
        require(expected.matches(Regex("^[a-fA-F0-9]{64}$"))) { "PyPI SHA-256 digest is missing" }
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(MessageDigest.isEqual(actual.lowercase().toByteArray(), expected.lowercase().toByteArray())) { "Wheel SHA-256 verification failed" }

        val base = packageRoot(root)
        val targetName = key + "-" + versionText
        val target = File(base, targetName).canonicalFile
        require(target.parentFile == base.canonicalFile) { "Invalid package destination" }
        if (target.isDirectory) {
            val manifestFile = File(target, "codespace-package.json")
            if (manifestFile.isFile) {
                val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
                require(normalized(manifest.optString("name")) == key && manifest.optString("version") == versionText) { "Existing package directory identity mismatch" }
                resolved[key] = version
                val previous = active.toSet()
                active.add(activeKey)
                try {
                    val oldDependencies = manifest.optJSONArray("dependencies") ?: JSONArray()
                    for (i in 0 until oldDependencies.length()) installOne(root, parseRequirement(oldDependencies.optString(i)), depth + 1, active, resolved, changes)
                } finally { active.clear(); active.addAll(previous) }
                return JSONObject(manifest.toString()).put("reused", true)
            }
            throw IllegalArgumentException("An unrecognized package directory already exists for $name==$versionText")
        }

        val stage = File(base, ".install-${System.nanoTime()}").apply { mkdirs() }
        var expanded = 0L
        var files = 0
        var metadataText = ""
        try {
            ZipInputStream(bytes.inputStream()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.replace('\\', '/')
                    require(!path.startsWith('/') && !path.split('/').any { it == ".." || it == "." } && !path.contains('\u0000')) { "Unsafe wheel entry path" }
                    require(!path.startsWith("${name.replace('-', '_')}.data/") && !path.contains(".data/")) { "Wheel uses .data install schemes, which are not supported" }
                    if (!entry.isDirectory) {
                        files++
                        require(files <= MAX_FILES) { "Wheel contains too many files" }
                        val lowerPath = path.lowercase(Locale.ROOT)
                        require(!listOf(".so", ".pyd", ".dll", ".dylib").any { lowerPath.endsWith(it) }) { "A universal wheel contains a native binary and is not accepted" }
                        val out = File(stage, path).canonicalFile
                        require(out.path.startsWith(stage.canonicalPath + File.separator)) { "Wheel path escaped install directory" }
                        out.parentFile?.mkdirs()
                        val data = readBounded(zip, MAX_FILE)
                        expanded += data.size
                        require(expanded <= MAX_EXPANDED) { "Wheel expanded beyond the 48 MB limit" }
                        out.writeBytes(data)
                        if (path.endsWith(".dist-info/METADATA")) metadataText = String(data, Charsets.UTF_8)
                    }
                    zip.closeEntry()
                }
            }
            require(metadataText.isNotBlank()) { "Wheel is missing package METADATA" }
            val metadataName = Regex("(?im)^Name:\\s*(.+)$").find(metadataText)?.groupValues?.get(1)?.trim()
                ?: throw IllegalArgumentException("Wheel metadata is missing Name")
            val metadataVersion = Regex("(?im)^Version:\\s*(.+)$").find(metadataText)?.groupValues?.get(1)?.trim()
                ?: throw IllegalArgumentException("Wheel metadata is missing Version")
            require(normalized(metadataName) == key && metadataVersion == versionText) { "Wheel metadata identity does not match the selected PyPI release" }

            val dependencyLines = parseRequiresDist(metadataText)
            require(dependencyLines.size <= MAX_DEPENDENCIES) { "Package declares more than $MAX_DEPENDENCIES dependencies" }
            val previousActive = active.toSet()
            active.add(activeKey)
            try {
                dependencyLines.forEach { dep ->
                    val dependency = parseRequirement(dep)
                    installOne(root, dependency, depth + 1, active, resolved, changes)
                }
            } finally { active.clear(); active.addAll(previousActive) }

            require(directoryBytes(base) <= MAX_TOTAL) { "Python packages would exceed the 120 MB storage limit" }
            val manifest = JSONObject().put("name", name).put("normalizedName", key).put("version", versionText)
                .put("wheel", selectedWheel.optString("filename")).put("sha256", expected.lowercase())
                .put("dependencies", JSONArray(dependencyLines)).put("installedAt", System.currentTimeMillis())
                .put("installer", "CodeSpace bounded pure-Python dependency resolver")
            File(stage, "codespace-package.json").writeText(manifest.toString(), Charsets.UTF_8)
            val replaced = base.listFiles()?.filter { candidate ->
                candidate.isDirectory && !candidate.name.startsWith(".") && candidate != target && runCatching {
                    val oldManifest = File(candidate, "codespace-package.json")
                    oldManifest.isFile && normalized(JSONObject(oldManifest.readText(Charsets.UTF_8)).optString("name")) == key
                }.getOrDefault(false)
            }.orEmpty()
            val backups = mutableListOf<Pair<File, File>>()
            try {
                replaced.forEach { old ->
                    val backup = File(base, ".rollback-${System.nanoTime()}-${backups.size}")
                    require(old.renameTo(backup)) { "Could not preserve previous installed version of $name" }
                    backups.add(old to backup)
                }
                require(stage.renameTo(target)) { "Could not activate installed package $name==$versionText" }
            } catch (e: Exception) {
                backups.asReversed().forEach { (old, backup) -> if (backup.exists()) backup.renameTo(old) }
                throw e
            }
            changes.add(InstallChange(target, backups))
            resolved[key] = version
            return manifest
        } finally {
            if (stage.exists()) stage.deleteRecursively()
        }
    }

    private fun parseRequiresDist(metadata: String): List<String> {
        val unfolded = mutableListOf<String>()
        metadata.lineSequence().forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && unfolded.isNotEmpty()) {
                unfolded[unfolded.lastIndex] = unfolded.last() + " " + line.trim()
            } else unfolded.add(line)
        }
        return unfolded.filter { it.startsWith("Requires-Dist:", true) }
            .map { it.substringAfter(':').trim() }
            .filter { it.isNotBlank() && shouldInstallRequirement(it) }
            .distinct()
    }

    /** Evaluates the common PEP 508 environment markers for the bundled CPython 3.13 runtime. */
    private fun shouldInstallRequirement(raw: String): Boolean {
        val marker = raw.substringAfter(';', "").trim()
        if (marker.isBlank()) return true
        // Dependencies activated only by an unrequested extra are intentionally omitted.
        val groups = marker.trim().removePrefix("(").removeSuffix(")").split(Regex("\\s+or\\s+", RegexOption.IGNORE_CASE))
        return groups.any { group ->
            group.trim().removePrefix("(").removeSuffix(")").split(Regex("\\s+and\\s+", RegexOption.IGNORE_CASE)).all { atom -> evaluateMarkerAtom(atom.trim()) }
        }
    }

    private fun evaluateMarkerAtom(atom: String): Boolean {
        val m = Regex("^([A-Za-z_][A-Za-z0-9_]*|['\"][^'\"]*['\"])\\s*(not in|in|===|==|!=|<=|>=|~=|<|>)\\s*([A-Za-z_][A-Za-z0-9_]*|['\"][^'\"]*['\"])$", RegexOption.IGNORE_CASE).matchEntire(atom)
            ?: throw IllegalArgumentException("Unsupported PEP 508 dependency marker: $atom")
        val left = m.groupValues[1]
        val op = m.groupValues[2].lowercase(Locale.ROOT)
        val right = m.groupValues[3]
        val leftIsVariable = left.firstOrNull()?.isLetter() == true || left.firstOrNull() == '_'
        val rightIsVariable = right.firstOrNull()?.isLetter() == true || right.firstOrNull() == '_'
        require(leftIsVariable.xor(rightIsVariable)) { "A PEP 508 marker must compare one supported variable with one quoted string: $atom" }
        val variable = (if (leftIsVariable) left else right).lowercase(Locale.ROOT)
        val expected = (if (leftIsVariable) right else left).substring(1).dropLast(1)
        val machine = when (Build.SUPPORTED_ABIS.firstOrNull()?.lowercase(Locale.ROOT)) {
            "arm64-v8a" -> "aarch64"
            "armeabi-v7a" -> "armv7l"
            "x86_64" -> "x86_64"
            "x86" -> "i686"
            else -> "unknown"
        }
        val actual = when (variable) {
            "python_version" -> "3.13"
            "python_full_version" -> TARGET_PYTHON.toString()
            "implementation_name" -> "cpython"
            "platform_python_implementation" -> "CPython"
            "os_name" -> "posix"
            "sys_platform" -> "linux"
            "platform_system" -> "Linux"
            "platform_machine" -> machine
            "extra" -> ""
            else -> throw IllegalArgumentException("Unsupported PEP 508 marker variable: $variable")
        }
        if (op == "in" || op == "not in") {
            // PEP 508: the left operand must be a substring of the right operand.
            val leftValue = if (leftIsVariable) actual else expected
            val rightValue = if (leftIsVariable) expected else actual
            val contains = rightValue.contains(leftValue)
            return if (op == "in") contains else !contains
        }
        val versionMarker = variable == "python_version" || variable == "python_full_version"
        if (op == "~=") {
            require(leftIsVariable && versionMarker) { "The PEP 508 ~= marker operator is only supported with a Python version variable on the left" }
            val a = parseVersion(actual) ?: throw IllegalArgumentException("Invalid bundled Python version")
            return satisfies(a, "~=$expected")
        }
        val comparison = if (versionMarker) {
            val a = parseVersion(actual) ?: throw IllegalArgumentException("Invalid bundled Python version")
            val b = parseVersion(expected) ?: throw IllegalArgumentException("Unsupported Python version marker: $expected")
            a.compareTo(b)
        } else actual.lowercase(Locale.ROOT).compareTo(expected.lowercase(Locale.ROOT))
        val effectiveOp = if (leftIsVariable) op else when (op) {
            "<" -> ">"; "<=" -> ">="; ">" -> "<"; ">=" -> "<="; else -> op
        }
        return when (effectiveOp) {
            "==", "===" -> comparison == 0
            "!=" -> comparison != 0
            ">=" -> comparison >= 0
            "<=" -> comparison <= 0
            ">" -> comparison > 0
            "<" -> comparison < 0
            else -> false
        }
    }

    private fun parseRequirement(raw: String): Requirement {
        val spec = raw.trim()
        require(spec.length in 1..240 && !spec.contains('\u0000')) { "Invalid Python package requirement" }
        val base = spec.substringBefore(';').trim()
        require(!base.contains("@") && !base.contains("://")) { "Direct URL dependencies are not supported" }
        val match = Regex("^([A-Za-z0-9][A-Za-z0-9._-]{0,99})\\s*(.*)$").matchEntire(base)
            ?: throw IllegalArgumentException("Unsupported Python requirement: $raw")
        val name = match.groupValues[1]
        require(namePattern.matches(name)) { "Invalid Python package name" }
        var specifier = match.groupValues[2].trim()
        if (specifier.startsWith("(") && specifier.endsWith(")")) specifier = specifier.substring(1, specifier.length - 1).trim()
        specifier = specifier.replace(Regex("\\s*,\\s*"), ",")
            .replace(Regex("\\s*(==|!=|~=|>=|<=|>|<)\\s*"), "$1")
        require(!base.contains("[") && !base.contains("]")) { "Python extras are not supported by the Android installer" }
        require(specifier.length <= 120 && !specifier.contains(";") && !specifier.contains(" ") || specifier.isBlank()) {
            "Use a package name with ordinary PEP 440 constraints, such as requests>=2.31,<3"
        }
        if (specifier.isNotBlank()) require(specifier.split(',').all { it.matches(Regex("^(==|!=|~=|>=|<=|>|<)\\s*[A-Za-z0-9.*+_-]+$")) }) {
            "Unsupported PEP 440 version constraint: $specifier"
        }
        return Requirement(name, specifier)
    }

    /** Evaluate the supported PEP 440 Requires-Python subset against the exact
     * CPython version bundled by the pinned Chaquopy plugin. Unsupported syntax
     * is rejected rather than allowing a wheel which may not import. */
    private fun supportsTargetPython(raw: String): Boolean {
        if (raw.isBlank()) return true
        return satisfies(TARGET_PYTHON, raw)
    }

    private fun parseVersion(raw: String): PyVersion? {
        val value = raw.trim()
        if (!value.matches(Regex("^[0-9]+(?:\\.[0-9]+)*$"))) return null
        val parts = value.split('.').map { it.toLongOrNull() ?: return null }
        return PyVersion(parts)
    }

    private fun selectVersion(metadata: JSONObject, specifier: String): String {
        val releases = metadata.optJSONObject("releases") ?: JSONObject()
        val candidates = releases.keys().asSequence().filter { version ->
            val parsed = parseVersion(version) ?: return@filter false
            if (!satisfies(parsed, specifier)) return@filter false
            val files = releases.optJSONArray(version) ?: return@filter false
            // Skip newer source/native-only releases, yanked universal wheels,
            // and files whose Requires-Python excludes the embedded interpreter.
            (0 until files.length()).any { index ->
                val file = files.optJSONObject(index) ?: return@any false
                val requiresPython = file.optString("requires_python", "")
                file.optString("packagetype") == "bdist_wheel" &&
                    file.optString("filename").lowercase(Locale.ROOT).endsWith("-py3-none-any.whl") &&
                    !file.optBoolean("yanked", false) && file.optLong("size", -1L) in 1..MAX_WHEEL && supportsTargetPython(requiresPython)
            }
        }.sortedWith(Comparator { a, b -> (parseVersion(b)!!).compareTo(parseVersion(a)!!) }).toList()
        return candidates.firstOrNull() ?: throw IllegalArgumentException("No stable PyPI release with a non-yanked py3-none-any wheel satisfies '${specifier.ifBlank { "latest" }}'")
    }

    private fun satisfies(version: PyVersion, rawSpecifier: String): Boolean {
        if (rawSpecifier.isBlank()) return true
        return rawSpecifier.split(',').all { raw ->
            val m = Regex("^(==|!=|~=|>=|<=|>|<)\\s*([A-Za-z0-9.*+_-]+)$").matchEntire(raw.trim()) ?: return@all false
            val op = m.groupValues[1]
            val token = m.groupValues[2]
            if (token.endsWith(".*")) {
                if (op != "==" && op != "!=") return@all false
                val prefix = token.removeSuffix(".*")
                val matches = version.toString() == prefix || version.toString().startsWith("$prefix.")
                return@all if (op == "==") matches else !matches
            }
            val bound = parseVersion(token) ?: return@all false
            val cmp = version.compareTo(bound)
            when (op) {
                "==", "===" -> cmp == 0
                "!=" -> cmp != 0
                ">=" -> cmp >= 0
                "<=" -> cmp <= 0
                ">" -> cmp > 0
                "<" -> cmp < 0
                "~=" -> {
                    val parts = bound.parts
                    val upper = if (parts.size <= 1) PyVersion(listOf(parts[0] + 1, 0))
                    else PyVersion(parts.dropLast(1).mapIndexed { index, n -> if (index == parts.size - 2) n + 1 else n } + 0L)
                    cmp >= 0 && version < upper
                }
                else -> false
            }
        }
    }

    @Synchronized
    fun remove(root: File, rawName: String): JSONObject {
        require(namePattern.matches(rawName)) { "Invalid package name" }
        val base = packageRoot(root)
        val dirs = base.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        val matches = dirs.filter { dir ->
            val meta = File(dir, "codespace-package.json")
            if (!meta.isFile) false else try { normalized(JSONObject(meta.readText()).optString("name")) == normalized(rawName) } catch (_: Exception) { false }
        }
        require(matches.isNotEmpty()) { "Python package is not installed: $rawName" }
        matches.forEach { target ->
            require(target.canonicalFile.parentFile == base.canonicalFile) { "Invalid package path" }
            require(target.deleteRecursively()) { "Could not remove Python package" }
        }
        return JSONObject().put("removed", rawName).put("removedVersions", matches.size).put("ok", true)
    }

    private fun packageRoot(root: File): File {
        val project = root.canonicalFile
        require(project.isDirectory) { "Local project folder does not exist" }
        val base = File(project, ".codespace-python/site-packages").canonicalFile
        require(base.path.startsWith(project.path + File.separator)) { "Invalid Python package directory" }
        base.mkdirs()
        return base
    }

    private fun directoryBytes(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
