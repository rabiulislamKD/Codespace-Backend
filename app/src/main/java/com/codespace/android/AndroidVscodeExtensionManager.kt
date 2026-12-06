package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Android Local's conservative VS Code Web-extension package manager.
 *
 * Only the fixed Open VSX HTTPS origin is contacted. VSIX files are validated and
 * extracted into app-private storage; extension code is never executed by this class.
 * Web Worker activation is performed by the WebView after a separate permission prompt.
 * Node-only extensions are deliberately not advertised by this Android-local backend.
 */
internal object AndroidVscodeExtensionManager {
    private const val API_BASE = "https://open-vsx.org/api"
    private const val API_VERSION = "1.90.0"
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    private const val MAX_VSIX_BYTES = 20 * 1024 * 1024
    private const val MAX_FILES = 5000
    private const val MAX_TOTAL_UNCOMPRESSED = 80L * 1024L * 1024L
    private const val MAX_ENTRY_UNCOMPRESSED = 20L * 1024L * 1024L
    private const val MAX_BROWSER_ENTRY = 8L * 1024L * 1024L
    private const val MAX_CACHED_CANDIDATES = 24
    private const val MAX_CACHED_CANDIDATE_BYTES = 120L * 1024L * 1024L
    private const val MAX_INSTALLED_EXTENSIONS = 24
    private const val MAX_INSTALLED_BYTES = 256L * 1024L * 1024L
    private const val CANDIDATE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    private data class Candidate(
        val id: String,
        val namespace: String,
        val name: String,
        val version: String,
        val displayName: String,
        val description: String,
        val icon: String,
        val downloads: Long,
        val rating: Double,
        val ratingCount: Long,
        val verified: Boolean,
        val downloadUrl: String,
        val sha256Url: String
    )

    private data class Inspection(
        val packageJson: JSONObject,
        val browserPath: String,
        val commands: JSONArray,
        val engines: String,
        val checksumVerified: Boolean,
        val checksum: String,
        val browserSha256: String
    )

    @Synchronized
    fun search(filesDir: File, body: JSONObject): JSONObject {
        val query = body.optString("query", "").trim().take(120)
        val recommended = query.isEmpty() && body.optBoolean("recommended", false)
        require(query.isNotEmpty() || recommended) { "Type a name to search compatible VS Code extensions" }
        val requestedSize = body.optInt("size", 4).coerceIn(1, 4)
        val params = buildString {
            append("size=40&sortBy=downloadCount&sortOrder=desc")
            if (query.isNotEmpty()) append("&query=").append(URLEncoder.encode(query, "UTF-8"))
        }
        val searchJson = JSONObject(String(request("$API_BASE/-/search?$params", MAX_RESPONSE_BYTES), Charsets.UTF_8))
        val raw = searchJson.optJSONArray("extensions") ?: searchJson.optJSONArray("results") ?: JSONArray()
        val cacheRoot = candidatesRoot(filesDir)
        cacheRoot.mkdirs()
        pruneCandidateCache(cacheRoot)
        val results = JSONArray()
        var inspected = 0
        var rejected = 0
        // Bounded probing keeps marketplace discovery usable on memory-constrained Android devices.
        val probeLimit = minOf(raw.length(), 8)
        for (index in 0 until probeLimit) {
            if (results.length() >= requestedSize) break
            val row = raw.optJSONObject(index) ?: continue
            inspected++
            try {
                val candidate = normalize(row)
                if (candidate == null) { rejected++; continue }
                val candidateKey = extensionKey(candidate.id, candidate.version)
                val vsix = File(cacheRoot, "$candidateKey.vsix")
                val meta = File(cacheRoot, "$candidateKey.json")
                val inspection = if (vsix.isFile && vsix.length() in 1..MAX_VSIX_BYTES.toLong() &&
                    System.currentTimeMillis() - vsix.lastModified() < CANDIDATE_TTL_MS && meta.isFile) {
                    val cachedMeta = runCatching { JSONObject(meta.readText()) }.getOrNull()
                    if (cachedMeta != null && cachedMeta.optString("id") == candidate.id &&
                        cachedMeta.optString("version") == candidate.version && cachedMeta.optBoolean("checksumVerified") &&
                        cachedMeta.optString("checksum").matches(Regex("(?i)^[a-f0-9]{64}$")) &&
                        sha256(vsix.readBytes()).equals(cachedMeta.optString("checksum"), true)) {
                        inspectVsix(vsix, candidate, true, cachedMeta.optString("checksum"))
                    } else null
                } else null
                val valid = inspection ?: downloadAndInspect(candidate, vsix, meta)
                if (valid == null) { rejected++; continue }
                results.put(JSONObject()
                    .put("id", candidate.id)
                    .put("namespace", candidate.namespace)
                    .put("name", candidate.name)
                    .put("displayName", valid.packageJson.optString("displayName", candidate.displayName).ifBlank { candidate.displayName })
                    .put("publisher", candidate.namespace)
                    .put("version", candidate.version)
                    .put("description", valid.packageJson.optString("description", candidate.description).take(500))
                    .put("license", valid.packageJson.optString("license", "").take(120))
                    .put("icon", candidate.icon)
                    .put("downloads", candidate.downloads)
                    .put("rating", candidate.rating)
                    .put("ratingCount", candidate.ratingCount)
                    .put("namespaceVerified", candidate.verified)
                    .put("publisherSignatureVerified", false)
                    .put("hostType", "web")
                    .put("runtime", "CodeSpace Android Web Extension Host")
                    .put("compatibilityLabel", "Android Web-compatible")
                    .put("apiVersion", API_VERSION)
                    .put("engines", valid.engines)
                    .put("commands", valid.commands)
                    .put("candidateKey", candidateKey)
                    .put("checksumVerified", valid.checksumVerified)
                    .put("integrityStatus", if (valid.checksumVerified) "sha256-verified" else "registry-checksum-not-provided")
                    .put("installable", true)
                    .put("compatible", true))
            } catch (_: Exception) {
                rejected++
            }
        }
        return JSONObject()
            .put("query", query)
            .put("recommended", recommended)
            .put("source", "Open VSX")
            .put("resultLimit", requestedSize)
            .put("compatibilityFilter", "CodeSpace Android Web Extension Host only; registry SHA-256 required")
            .put("inspected", inspected)
            .put("filteredOut", rejected)
            .put("items", results)
    }

    @Synchronized
    fun install(filesDir: File, body: JSONObject): JSONObject {
        val id = body.optString("id", "").trim()
        val version = body.optString("version", "").trim()
        require(ID_PATTERN.matches(id)) { "Invalid extension identity" }
        require(VERSION_PATTERN.matches(version)) { "Invalid extension version" }
        val key = extensionKey(id, version)
        val candidates = candidatesRoot(filesDir)
        val vsix = File(candidates, "$key.vsix").canonicalFile
        val metadataFile = File(candidates, "$key.json").canonicalFile
        require(vsix.parentFile == candidates.canonicalFile && vsix.isFile) {
            "This extension candidate is missing or expired. Search the marketplace again before installing."
        }
        require(vsix.length() in 1..MAX_VSIX_BYTES.toLong()) { "VSIX is empty or exceeds the 20 MB Android install limit" }
        require(System.currentTimeMillis() - vsix.lastModified() <= CANDIDATE_TTL_MS) {
            "This extension candidate expired. Search the marketplace again before installing."
        }
        val cached = (if (metadataFile.isFile) runCatching { JSONObject(metadataFile.readText()) }.getOrNull() else null)
            ?: throw IllegalArgumentException("Cached Marketplace metadata is missing or damaged")
        require(cached.optString("id") == id && cached.optString("version") == version) {
            "Cached Marketplace metadata does not match the selected extension"
        }
        require(cached.optBoolean("checksumVerified") && cached.optString("checksum").matches(Regex("(?i)^[a-f0-9]{64}$"))) {
            "This package has no verified registry SHA-256 checksum and cannot be installed on Android"
        }
        val actualChecksum = sha256(vsix.readBytes())
        require(actualChecksum.equals(cached.optString("checksum"), true)) { "Cached VSIX changed after Marketplace validation" }
        val candidate = Candidate(
            id = id,
            namespace = id.substringBefore('.'),
            name = id.substringAfter('.', ""),
            version = version,
            displayName = cached.optString("displayName", id),
            description = cached.optString("description", ""),
            icon = cached.optString("icon", ""),
            downloads = cached.optLong("downloads", 0),
            rating = cached.optDouble("rating", 0.0),
            ratingCount = cached.optLong("ratingCount", 0),
            verified = cached.optBoolean("verified", false),
            downloadUrl = cached.optString("downloadUrl", ""),
            sha256Url = cached.optString("sha256Url", "")
        )
        val inspection = inspectVsix(vsix, candidate, cached.optBoolean("checksumVerified"), cached.optString("checksum"))
            ?: throw IllegalArgumentException("VSIX failed the Android Web Extension Host compatibility checks")
        val installedRoot = installedRoot(filesDir).canonicalFile
        installedRoot.mkdirs()
        // Remove abandoned staging directories from a process death before enforcing quotas.
        installedRoot.listFiles()?.filter { it.isDirectory && INSTALLING_KEY_PATTERN.matches(it.name) }?.forEach { stale ->
            if (!stale.deleteRecursively()) throw IllegalStateException("Could not clean an incomplete extension installation")
        }
        val otherInstalled = installedRoot.listFiles()?.filter { it.isDirectory && KEY_PATTERN.matches(it.name) && it.name != key }.orEmpty()
        val usedInstalledBytes = otherInstalled.sumOf { directorySize(it, MAX_INSTALLED_BYTES) }
        val target = File(installedRoot, key).canonicalFile
        require(target.parentFile == installedRoot) { "Invalid extension install destination" }
        if (target.isDirectory) {
            val stateFile = File(target, "codespace-install.json")
            val existing = if (stateFile.isFile) runCatching { JSONObject(stateFile.readText()) }.getOrNull() else null
            val browserPath = existing?.optString("browserPath", "").orEmpty()
            val browserFile = if (browserPath.isNotBlank() && safeRelativePath(browserPath)) File(target, browserPath).canonicalFile else null
            val existingIsValid = existing != null && existing.optString("id") == id &&
                existing.optString("version") == version && existing.optString("key") == key &&
                existing.optString("hostType") == "web" && existing.optBoolean("checksumVerified") &&
                browserFile != null && browserFile.path.startsWith(target.path + File.separator) && browserFile.isFile &&
                browserFile.length() in 1..MAX_BROWSER_ENTRY &&
                existing.optString("browserSha256").matches(Regex("(?i)^[a-f0-9]{64}$")) &&
                sha256(browserFile.readBytes()).equals(existing.optString("browserSha256"), true)
            if (existingIsValid) {
                return JSONObject().put("ok", true).put("alreadyInstalled", true).put("id", id).put("version", version).put("key", key)
                    .put("hostType", "web").put("runtime", "CodeSpace Android Web Extension Host")
                    .put("checksumVerified", true).put("activation", "not-started")
            }
            if (!target.deleteRecursively()) throw IllegalStateException("A damaged installed extension cannot be safely replaced")
        }
        require(otherInstalled.size < MAX_INSTALLED_EXTENSIONS) { "Android extension storage reached its ${MAX_INSTALLED_EXTENSIONS}-extension limit" }
        require(usedInstalledBytes < MAX_INSTALLED_BYTES) { "Android extension storage reached its 256 MB limit" }
        val staging = File(installedRoot, "$key.installing")
        if (staging.exists()) staging.deleteRecursively()
        if (!staging.mkdirs()) throw IllegalStateException("Could not create the temporary extension install directory")
        try {
            extractPayload(vsix, staging)
            val verifiedAgain = inspectExtracted(staging, candidate, inspection.checksumVerified, inspection.checksum)
                ?: throw IllegalArgumentException("Extracted extension failed its second manifest/entry-point review")
            val stagedBytes = directorySize(staging, MAX_INSTALLED_BYTES)
            require(usedInstalledBytes + stagedBytes <= MAX_INSTALLED_BYTES) { "Installing this package would exceed the 256 MB Android extension-storage limit" }
            val installState = JSONObject()
                .put("id", id)
                .put("key", key)
                .put("version", version)
                .put("installedAt", System.currentTimeMillis())
                .put("source", "Open VSX")
                .put("hostType", "web")
                .put("runtime", "CodeSpace Android Web Extension Host")
                .put("apiVersion", API_VERSION)
                .put("browserPath", verifiedAgain.browserPath)
                .put("browserSha256", verifiedAgain.browserSha256)
                .put("engines", verifiedAgain.engines)
                .put("commands", verifiedAgain.commands)
                .put("checksumVerified", verifiedAgain.checksumVerified)
                .put("checksum", verifiedAgain.checksum)
            File(staging, "codespace-install.json").writeText(installState.toString(2), Charsets.UTF_8)
            if (target.exists() && !target.deleteRecursively()) throw IllegalStateException("Could not replace a stale extension directory")
            if (!staging.renameTo(target)) throw IllegalStateException("Could not atomically publish the validated extension package")
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
        return JSONObject()
            .put("ok", true)
            .put("id", id)
            .put("version", version)
            .put("key", key)
            .put("hostType", "web")
            .put("runtime", "CodeSpace Android Web Extension Host")
            .put("browserPath", inspection.browserPath)
            .put("commands", inspection.commands)
            .put("checksumVerified", inspection.checksumVerified)
            .put("activation", "not-started")
            .put("note", "Package installed. Extension code has not run; activate it after the explicit run permission prompt.")
    }

    fun installed(filesDir: File): JSONObject {
        val root = installedRoot(filesDir)
        root.mkdirs()
        val items = JSONArray()
        root.listFiles()?.filter { it.isDirectory && KEY_PATTERN.matches(it.name) }?.forEach { dir ->
            try {
                val stateFile = File(dir, "codespace-install.json")
                val manifestFile = File(dir, "package.json")
                if (!stateFile.isFile || !manifestFile.isFile) return@forEach
                val state = JSONObject(stateFile.readText())
                val pkg = JSONObject(manifestFile.readText())
                val installedId = state.optString("id")
                if (state.optString("key") != dir.name || state.optString("hostType") != "web" ||
                    !ID_PATTERN.matches(installedId) || !pkg.optString("publisher").equals(installedId.substringBefore('.'), true) ||
                    !pkg.optString("name").equals(installedId.substringAfter('.'), true) ||
                    pkg.optString("version") != state.optString("version") || !state.optBoolean("checksumVerified")) return@forEach
                items.put(JSONObject()
                    .put("key", dir.name)
                    .put("id", state.optString("id"))
                    .put("version", state.optString("version"))
                    .put("displayName", pkg.optString("displayName", pkg.optString("name", state.optString("id"))))
                    .put("publisher", pkg.optString("publisher", state.optString("id").substringBefore('.')))
                    .put("description", pkg.optString("description", "").take(300))
                    .put("license", pkg.optString("license", "").take(120))
                    .put("runtime", state.optString("runtime", "CodeSpace Android Web Extension Host"))
                    .put("hostType", "web")
                    .put("apiVersion", state.optString("apiVersion", API_VERSION))
                    .put("browserPath", state.optString("browserPath"))
                    .put("engines", state.optString("engines"))
                    .put("commands", state.optJSONArray("commands") ?: JSONArray())
                    .put("checksumVerified", state.optBoolean("checksumVerified"))
                    .put("enabled", true)
                    .put("installedAt", state.optLong("installedAt", 0)))
            } catch (_: Exception) {
                // A damaged registry entry is omitted instead of being exposed as installed.
            }
        }
        return JSONObject().put("items", items).put("runtime", "CodeSpace Android Web Extension Host").put("apiVersion", API_VERSION)
    }

    @Synchronized
    fun uninstall(filesDir: File, body: JSONObject): JSONObject {
        val key = body.optString("key", "")
        require(KEY_PATTERN.matches(key)) { "Invalid installed extension key" }
        val root = installedRoot(filesDir).canonicalFile
        val target = File(root, key).canonicalFile
        require(target.parentFile == root) { "Invalid extension uninstall path" }
        if (target.exists() && !target.deleteRecursively()) throw IllegalStateException("Could not remove the installed extension files")
        return JSONObject().put("ok", true).put("key", key).put("removed", true)
    }

    /** Returns only the validated browser entry point, never an arbitrary filesystem path. */
    fun browserAsset(filesDir: File, body: JSONObject): JSONObject {
        val key = body.optString("key", "")
        require(KEY_PATTERN.matches(key)) { "Invalid installed extension key" }
        val root = installedRoot(filesDir).canonicalFile
        val dir = File(root, key).canonicalFile
        require(dir.parentFile == root && dir.isDirectory) { "Installed extension was not found" }
        val stateFile = File(dir, "codespace-install.json")
        require(stateFile.isFile) { "Installed extension metadata is missing" }
        val state = JSONObject(stateFile.readText())
        require(state.optString("key") == key && state.optString("hostType") == "web") { "This package is not installed for the Android Web Extension Host" }
        val expectedPath = state.optString("browserPath")
        val requestedPath = body.optString("path", expectedPath)
        require(requestedPath == expectedPath && safeRelativePath(requestedPath)) { "Only the registered browser entry point can be served" }
        val asset = File(dir, requestedPath).canonicalFile
        require(asset.path.startsWith(dir.path + File.separator) && asset.isFile) { "Extension browser entry point was not found" }
        require(asset.length() in 1..MAX_BROWSER_ENTRY) { "Extension browser entry point exceeds the 8 MB limit" }
        val bytes = asset.readBytes()
        val digest = sha256(bytes)
        require(state.optString("browserSha256").matches(Regex("(?i)^[a-f0-9]{64}$")) &&
            digest.equals(state.optString("browserSha256"), true)) { "Installed extension entry changed after package validation" }
        return JSONObject()
            .put("source", String(bytes, Charsets.UTF_8))
            .put("bytes", bytes.size)
            .put("sha256", sha256(bytes))
            .put("key", key)
    }

    private fun downloadAndInspect(candidate: Candidate, vsix: File, metadataFile: File): Inspection? {
        var downloadUrl = candidate.downloadUrl
        var sha256Url = candidate.sha256Url
        if (downloadUrl.isBlank() || sha256Url.isBlank()) {
            val detailUrl = "$API_BASE/${segment(candidate.namespace)}/${segment(candidate.name)}/${segment(candidate.version)}"
            val detail = JSONObject(String(request(detailUrl, MAX_RESPONSE_BYTES), Charsets.UTF_8))
            val files = detail.optJSONObject("files") ?: detail.optJSONObject("extension")?.optJSONObject("files")
            if (downloadUrl.isBlank()) downloadUrl = files?.optString("download", "") ?: ""
            if (sha256Url.isBlank()) sha256Url = files?.optString("sha256", "") ?: ""
        }
        if (downloadUrl.isBlank() || sha256Url.isBlank()) return null
        val bytes = requestTrustedOpenVsx(downloadUrl, MAX_VSIX_BYTES)
        if (bytes.size < 4 || bytes[0] != 0x50.toByte() || bytes[1] != 0x4b.toByte()) return null
        var checksumVerified = false
        var checksum = ""
        if (sha256Url.isNotBlank()) {
            val checksumRaw = if (sha256Url.matches(Regex("(?i)^[a-f0-9]{64}$"))) sha256Url
                else String(requestTrustedOpenVsx(sha256Url, 4096), Charsets.UTF_8)
            checksum = Regex("(?i)\\b[a-f0-9]{64}\\b").find(checksumRaw)?.value?.lowercase().orEmpty()
            require(checksum.isNotBlank()) { "Registry published a SHA-256 resource, but it did not contain a valid digest" }
            require(sha256(bytes).equals(checksum, true)) { "VSIX SHA-256 checksum does not match the Open VSX registry" }
            checksumVerified = true
        }
        vsix.parentFile?.mkdirs()
        val temp = File(vsix.parentFile, vsix.name + ".download")
        try {
            FileOutputStream(temp).use { it.write(bytes) }
            val inspected = inspectVsix(temp, candidate, checksumVerified, checksum) ?: return null
            if (vsix.exists() && !vsix.delete()) throw IllegalStateException("Could not replace cached Marketplace candidate")
            if (!temp.renameTo(vsix)) throw IllegalStateException("Could not store validated Marketplace candidate")
            metadataFile.writeText(JSONObject()
                .put("id", candidate.id).put("version", candidate.version)
                .put("displayName", candidate.displayName).put("description", candidate.description)
                .put("icon", candidate.icon).put("downloads", candidate.downloads)
                .put("rating", candidate.rating).put("ratingCount", candidate.ratingCount)
                .put("namespaceVerified", candidate.verified)
                    .put("publisherSignatureVerified", false).put("downloadUrl", downloadUrl)
                .put("sha256Url", sha256Url).put("checksumVerified", checksumVerified)
                .put("checksum", checksum).toString(), Charsets.UTF_8)
            vsix.parentFile?.let { pruneCandidateCache(it, vsix.nameWithoutExtension) }
            return inspected
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun normalize(row: JSONObject): Candidate? {
        val nested = row.optJSONObject("extension")
        val namespace = row.optString("namespace", nested?.optString("namespace", "") ?: "").trim()
        val name = row.optString("name", nested?.optString("name", "") ?: "").trim()
        val version = row.optString("version", nested?.optString("version", "") ?: "").trim()
        if (!NAMESPACE_PATTERN.matches(namespace) || !NAME_PATTERN.matches(name) || !VERSION_PATTERN.matches(version)) return null
        val files = row.optJSONObject("files") ?: nested?.optJSONObject("files") ?: JSONObject()
        val id = "$namespace.$name"
        return Candidate(
            id = id, namespace = namespace, name = name, version = version,
            displayName = row.optString("displayName", nested?.optString("displayName", name) ?: name).take(120),
            description = row.optString("description", nested?.optString("description", "") ?: "").take(500),
            icon = files.optString("icon", row.optString("icon", "")),
            downloads = row.optLong("downloadCount", row.optLong("downloads", 0)),
            rating = row.optDouble("averageRating", row.optDouble("rating", 0.0)),
            ratingCount = row.optLong("reviewCount", row.optLong("ratingCount", 0)),
            verified = row.optBoolean("verified", row.optString("namespaceAccess") == "verified"),
            downloadUrl = files.optString("download", row.optString("downloadUrl", "")),
            sha256Url = files.optString("sha256", "")
        )
    }

    private fun inspectVsix(file: File, candidate: Candidate, checksumVerified: Boolean, checksum: String): Inspection? {
        val zip = runCatching { ZipFile(file) }.getOrNull() ?: return null
        zip.use { archive ->
            val entries = validateArchive(archive) ?: return null
            val manifestEntry = entries["extension/package.json"] ?: return null
            if (manifestEntry.size !in 1..(2L * 1024L * 1024L)) return null
            val packageJson = runCatching { JSONObject(String(readEntry(archive, manifestEntry, 2 * 1024 * 1024), Charsets.UTF_8)) }.getOrNull() ?: return null
            if (!packageJson.optString("publisher").equals(candidate.namespace, true) ||
                !packageJson.optString("name").equals(candidate.name, true) || packageJson.optString("version") != candidate.version) return null
            val engines = packageJson.optJSONObject("engines")?.optString("vscode", "") ?: ""
            if (!engineCompatible(engines)) return null
            if ((packageJson.optJSONArray("extensionDependencies")?.length() ?: 0) > 0 ||
                packageJson.optJSONObject("dependencies")?.keys()?.hasNext() == true) return null
            val browserRaw = packageJson.optString("browser", "").trim()
            if (browserRaw.isBlank()) return null
            val browserPath = normalizeEntryPath(browserRaw) ?: return null
            if (!browserPath.endsWith(".js", true)) return null
            val entry = entries["extension/$browserPath"] ?: return null
            if (entry.isDirectory || entry.size !in 1..MAX_BROWSER_ENTRY) return null
            val entryBytes = readEntry(archive, entry, MAX_BROWSER_ENTRY.toInt())
            val code = String(entryBytes, Charsets.UTF_8)
            if (!webCodeLooksCompatible(code)) return null
            val contributes = packageJson.optJSONObject("contributes") ?: JSONObject()
            val unsupported = contributes.keys().asSequence().filter { it !in SUPPORTED_CONTRIBUTIONS }.take(5).toList()
            if (unsupported.isNotEmpty()) return null
            val rawCommands = contributes.optJSONArray("commands") ?: JSONArray()
            val commands = JSONArray()
            for (i in 0 until rawCommands.length()) {
                val command = rawCommands.optJSONObject(i) ?: continue
                val id = command.optString("command", "")
                val title = command.optString("title", "").trim()
                if (COMMAND_PATTERN.matches(id) && title.isNotBlank()) {
                    commands.put(JSONObject().put("command", id).put("title", title.take(100)).put("category", command.optString("category", "").take(80)))
                }
            }
            if (commands.length() == 0) return null
            return Inspection(packageJson, browserPath, commands, engines, checksumVerified, checksum, sha256(entryBytes))
        }
    }

    private fun inspectExtracted(directory: File, candidate: Candidate, checksumVerified: Boolean, checksum: String): Inspection? {
        val manifestFile = File(directory, "package.json")
        if (!manifestFile.isFile || manifestFile.length() !in 1..(2L * 1024L * 1024L)) return null
        val pkg = runCatching { JSONObject(manifestFile.readText()) }.getOrNull() ?: return null
        if (!pkg.optString("publisher").equals(candidate.namespace, true) || !pkg.optString("name").equals(candidate.name, true) || pkg.optString("version") != candidate.version) return null
        val engines = pkg.optJSONObject("engines")?.optString("vscode", "") ?: ""
        if (!engineCompatible(engines)) return null
        if ((pkg.optJSONArray("extensionDependencies")?.length() ?: 0) > 0 ||
            pkg.optJSONObject("dependencies")?.keys()?.hasNext() == true) return null
        val browser = normalizeEntryPath(pkg.optString("browser", "")) ?: return null
        if (!browser.endsWith(".js", true)) return null
        val entry = File(directory, browser).canonicalFile
        if (!entry.path.startsWith(directory.canonicalPath + File.separator) || !entry.isFile || entry.length() !in 1..MAX_BROWSER_ENTRY) return null
        val entryBytes = entry.readBytes()
        val code = String(entryBytes, Charsets.UTF_8)
        if (!webCodeLooksCompatible(code)) return null
        val contributes = pkg.optJSONObject("contributes") ?: JSONObject()
        if (contributes.keys().asSequence().any { it !in SUPPORTED_CONTRIBUTIONS }) return null
        val rawCommands = contributes.optJSONArray("commands") ?: JSONArray()
        val commands = JSONArray()
        for (i in 0 until rawCommands.length()) {
            val item = rawCommands.optJSONObject(i) ?: continue
            val command = item.optString("command", "")
            val title = item.optString("title", "").trim()
            if (COMMAND_PATTERN.matches(command) && title.isNotBlank()) commands.put(JSONObject().put("command", command).put("title", title.take(100)).put("category", item.optString("category", "").take(80)))
        }
        if (commands.length() == 0) return null
        return Inspection(pkg, browser, commands, engines, checksumVerified, checksum, sha256(entryBytes))
    }

    private fun validateArchive(zip: ZipFile): Map<String, ZipEntry>? {
        val entries = LinkedHashMap<String, ZipEntry>()
        val enumeration = zip.entries()
        var count = 0
        var total = 0L
        while (enumeration.hasMoreElements()) {
            val entry = enumeration.nextElement()
            count++
            if (count > MAX_FILES) return null
            val raw = entry.name
            if (raw.isBlank() || raw.contains('\\') || raw.startsWith('/') || Regex("^[A-Za-z]:").containsMatchIn(raw)) return null
            val clean = raw.removeSuffix("/")
            if (clean.isBlank() || clean.split('/').any { it.isBlank() || it == "." || it == ".." }) return null
            if (entry.size < 0 || entry.compressedSize < 0 || entry.size > MAX_ENTRY_UNCOMPRESSED) return null
            if (entry.size > 0 && (entry.compressedSize == 0L || entry.size > entry.compressedSize * 150L)) return null
            total += entry.size
            if (total > MAX_TOTAL_UNCOMPRESSED) return null
            if (entries.put(raw.removeSuffix("/"), entry) != null) return null
        }
        return entries
    }

    private fun extractPayload(vsix: File, destination: File) {
        val zip = ZipFile(vsix)
        zip.use { archive ->
            val entries = validateArchive(archive) ?: throw IllegalArgumentException("VSIX ZIP structure failed safety validation")
            var extracted = 0
            entries.values.forEach { entry ->
                val raw = entry.name
                if (!raw.startsWith("extension/")) return@forEach
                val relative = raw.removePrefix("extension/").removeSuffix("/")
                if (relative.isBlank()) return@forEach
                val normalized = normalizeEntryPath(relative) ?: throw IllegalArgumentException("Unsafe VSIX entry path")
                val target = File(destination, normalized).canonicalFile
                if (!target.path.startsWith(destination.canonicalPath + File.separator)) throw IllegalArgumentException("VSIX path escapes the extension directory")
                if (entry.isDirectory) {
                    if (!target.exists() && !target.mkdirs()) throw IllegalStateException("Could not create an extension directory")
                } else {
                    target.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IllegalStateException("Could not create an extension parent directory") }
                    if (target.exists()) throw IllegalArgumentException("VSIX contains duplicate extraction paths")
                    val data = readEntry(archive, entry, MAX_ENTRY_UNCOMPRESSED.toInt())
                    FileOutputStream(target).use { it.write(data) }
                    extracted++
                }
            }
            if (extracted == 0 || !File(destination, "package.json").isFile) throw IllegalArgumentException("VSIX does not contain extension/package.json")
        }
    }

    private fun readEntry(zip: ZipFile, entry: ZipEntry, maxBytes: Int): ByteArray {
        require(entry.size in 0..maxBytes.toLong()) { "VSIX entry exceeds its read limit" }
        val output = ByteArrayOutputStream(minOf(entry.size.toInt(), 64 * 1024))
        val crc = CRC32()
        var total = 0
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes || total.toLong() > entry.size) throw IllegalArgumentException("VSIX entry expanded beyond its declared size")
                output.write(buffer, 0, read)
                crc.update(buffer, 0, read)
            }
        }
        require(total.toLong() == entry.size) { "VSIX entry size mismatch" }
        if (entry.crc >= 0) require(crc.value == entry.crc) { "VSIX entry CRC checksum mismatch" }
        return output.toByteArray()
    }

    private fun pruneCandidateCache(root: File, keepKey: String? = null) {
        val files = root.listFiles()?.filter { it.isFile && it.name.endsWith(".vsix") }.orEmpty()
        val now = System.currentTimeMillis()
        files.filter { now - it.lastModified() > CANDIDATE_TTL_MS && it.nameWithoutExtension != keepKey }.forEach { file ->
            file.delete()
            File(root, file.nameWithoutExtension + ".json").delete()
        }
        val remaining = root.listFiles()?.filter { it.isFile && it.name.endsWith(".vsix") }.orEmpty()
            .sortedBy { it.lastModified() }
        var totalBytes = remaining.sumOf { it.length() }
        var count = remaining.size
        for (file in remaining) {
            if (count <= MAX_CACHED_CANDIDATES && totalBytes <= MAX_CACHED_CANDIDATE_BYTES) break
            if (file.nameWithoutExtension == keepKey) continue
            val removedBytes = file.length()
            if (file.delete()) {
                totalBytes -= removedBytes
                count--
                File(root, file.nameWithoutExtension + ".json").delete()
            }
        }
        root.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { meta ->
            val candidate = File(root, meta.nameWithoutExtension + ".vsix")
            if (!candidate.isFile) meta.delete()
        }
    }

    private fun directorySize(root: File, limit: Long): Long {
        if (!root.exists()) return 0L
        val pending = java.util.ArrayDeque<File>()
        pending.add(root)
        var total = 0L
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            if (current.isDirectory) current.listFiles()?.forEach { pending.add(it) }
            else if (current.isFile) {
                total += current.length()
                if (total > limit) return total
            }
        }
        return total
    }

    private fun request(rawUrl: String, maxBytes: Int): ByteArray = requestTrustedOpenVsx(rawUrl, maxBytes)

    private fun requestTrustedOpenVsx(rawUrl: String, maxBytes: Int): ByteArray {
        var current = URL(rawUrl)
        repeat(4) { redirectCount ->
            require(current.protocol.equals("https", true) && current.host.equals("open-vsx.org", true) &&
                (current.port == -1 || current.port == 443) && current.userInfo == null) {
                "Marketplace request blocked: only the official Open VSX HTTPS host is allowed"
            }
            // Fixed-origin requests only, no caller-controlled host, and redirects are revalidated.
            val approvedAddresses = AndroidNetworkGuard.requirePublicHost(current.host)
            require(approvedAddresses.isNotEmpty()) { "Open VSX did not resolve to a public address" }
            // Pin the actual TCP connection to an address validated above. The TLS layer still
            // receives the original DNS hostname for SNI and certificate hostname verification.
            val connection = current.openConnection(Proxy.NO_PROXY) as HttpsURLConnection
            connection.sslSocketFactory = PinnedOpenVsxSocketFactory(current.host, approvedAddresses)
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12000
            connection.readTimeout = 20000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json, application/octet-stream, text/plain")
            connection.setRequestProperty("User-Agent", "CodeSpace-Android-ExtensionManager/51.27")
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    val location = connection.getHeaderField("Location") ?: throw IllegalArgumentException("Open VSX returned a redirect without a location")
                    require(redirectCount < 3) { "Open VSX redirected too many times" }
                    current = URL(current, location)
                    require(current.host.equals("open-vsx.org", true) && current.protocol.equals("https", true)) {
                        "Open VSX download redirect left the trusted registry host"
                    }
                    return@repeat
                }
                require(status == HttpURLConnection.HTTP_OK) { "Open VSX returned HTTP $status" }
                val length = connection.contentLengthLong
                require(length <= maxBytes.toLong()) { "Open VSX response exceeds the ${maxBytes / (1024 * 1024)} MB size limit" }
                val output = ByteArrayOutputStream(if (length > 0) length.toInt() else 8192)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        require(total <= maxBytes) { "Open VSX response exceeds the ${maxBytes / (1024 * 1024)} MB size limit" }
                        output.write(buffer, 0, read)
                    }
                }
                return output.toByteArray()
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Open VSX did not return a package after redirects")
    }

    private class PinnedOpenVsxSocketFactory(
        private val expectedHost: String,
        private val pinnedAddresses: List<InetAddress>,
        private val delegate: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
    ) : SSLSocketFactory() {
        private fun connectRaw(port: Int, localAddress: InetAddress? = null, localPort: Int = 0): Socket {
            var lastError: Exception? = null
            for (address in pinnedAddresses) {
                val raw = Socket()
                try {
                    if (localAddress != null) raw.bind(InetSocketAddress(localAddress, localPort))
                    raw.connect(InetSocketAddress(address, port), 12_000)
                    return raw
                } catch (error: Exception) {
                    lastError = error
                    runCatching { raw.close() }
                }
            }
            throw java.io.IOException("No address validated for Open VSX could be reached", lastError)
        }

        private fun openPinned(host: String, port: Int, localAddress: InetAddress? = null, localPort: Int = 0): Socket {
            require(host.equals(expectedHost, true) && port == 443) { "Unexpected host or port for Open VSX TLS connection" }
            return delegate.createSocket(connectRaw(port, localAddress, localPort), expectedHost, port, true)
        }

        override fun createSocket(host: String, port: Int): Socket = openPinned(host, port)
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            openPinned(host, port, localHost, localPort)
        override fun createSocket(host: InetAddress, port: Int): Socket {
            require(port == 443 && host in pinnedAddresses) { "Open VSX attempted to use an unvalidated address" }
            return openPinned(expectedHost, port)
        }
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket {
            require(port == 443 && address in pinnedAddresses) { "Open VSX attempted to use an unvalidated address" }
            return openPinned(expectedHost, port, localAddress, localPort)
        }
        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket {
            require(host.equals(expectedHost, true) && port == 443) { "Unexpected host or port for Open VSX TLS connection" }
            if (!socket.isConnected) {
                val raw = connectRaw(port)
                socket.close()
                return delegate.createSocket(raw, expectedHost, port, true)
            }
            val remote = socket.remoteSocketAddress as? InetSocketAddress
            require(remote?.address in pinnedAddresses) { "Open VSX socket did not connect to a validated address" }
            return delegate.createSocket(socket, expectedHost, port, autoClose)
        }
        override fun createSocket(): Socket = throw UnsupportedOperationException("Unpinned Open VSX sockets are disabled")
        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites
    }

    private fun engineCompatible(range: String): Boolean {
        val value = range.trim()
        if (value.isBlank()) return false
        return value.split(Regex("\\s*\\|\\|\\s*")).any { clause ->
            val normalized = clause.trim().replace(Regex("(\\^|~|>=|<=|>|<|=)\\s+(?=v?\\d)")) { it.groupValues[1] }
            if (normalized.isBlank() || normalized == "*" || normalized.equals("latest", true)) return@any true
            normalized.split(Regex("\\s+")).filter { it.isNotBlank() }.all { token ->
                val match = Regex("^(\\^|~|>=|>|<=|<|=)?v?(\\d+(?:\\.\\d+){0,2}|\\d+(?:\\.\\d+)?\\.x|\\*)$", RegexOption.IGNORE_CASE).matchEntire(token) ?: return@all false
                val operator = match.groupValues[1].ifBlank { "=" }
                val wanted = match.groupValues[2]
                if (wanted == "*") return@all true
                if (wanted.endsWith(".x", true)) {
                    val prefix = wanted.substringBeforeLast('.').split('.')
                    return@all prefix.indices.all { (versionParts(API_VERSION).getOrElse(it) { 0 }).toString() == prefix[it] }
                }
                val comparison = compareVersions(API_VERSION, wanted)
                val target = versionParts(API_VERSION)
                val minimum = versionParts(wanted)
                when (operator) {
                    ">=" -> comparison >= 0
                    ">" -> comparison > 0
                    "<=" -> comparison <= 0
                    "<" -> comparison < 0
                    "^" -> comparison >= 0 && when {
                        minimum[0] > 0 -> target[0] == minimum[0]
                        minimum.getOrElse(1) { 0 } > 0 -> target[0] == 0 && target[1] == minimum[1]
                        else -> target[0] == 0 && target[1] == 0 && target[2] == minimum[2]
                    }
                    "~" -> comparison >= 0 && target[0] == minimum[0] && target[1] == minimum.getOrElse(1) { 0 }
                    else -> comparison == 0
                }
            }
        }
    }

    private fun webCodeLooksCompatible(code: String): Boolean {
        if (code.isBlank()) return false
        val codeForChecks = code.replace(Regex("\\bvscode\\.window\\b"), "vscodeWindow")
        val blocked = Regex("\\b(?:document|window|process|Buffer|__dirname|__filename|globalThis|self|navigator|location|indexedDB|caches|BroadcastChannel|Worker|SharedWorker|WebTransport|RTCPeerConnection|postMessage)\\b|require\\s*\\(\\s*['\"](?!vscode['\"])[^'\"]+['\"]\\s*\\)|\\b(?:importScripts|XMLHttpRequest|WebSocket|EventSource)\\b|\\bfetch\\s*\\(|\\b(?:eval|Function)\\s*\\(")
        if (blocked.containsMatchIn(codeForChecks)) return false
        if (Regex("\\b(?:import|export)\\s+(?:[^'\";]*?\\s+from\\s*)?['\"]|\\bimport\\s*\\(").containsMatchIn(codeForChecks)) return false
        val allow = setOf(
            "commands.registerCommand", "commands.getCommands", "window.registerTreeDataProvider", "window.createTreeView",
            "TreeItem", "TreeItemCollapsibleState", "ThemeIcon", "EventEmitter", "window.showInformationMessage",
            "window.showWarningMessage", "window.showErrorMessage", "window.createOutputChannel", "workspace.getConfiguration",
            "env.appName", "env.language", "env.uiKind", "version", "Uri.parse", "Uri.file", "ExtensionMode.Production",
            "ExtensionMode.Development", "Disposable"
        )
        val references = Regex("\\bvscode(?:\\.([A-Za-z_$][\\w$]*))(?:\\.([A-Za-z_$][\\w$]*))?").findAll(code)
            .map { it.groupValues[1] + if (it.groupValues[2].isNotBlank()) "." + it.groupValues[2] else "" }.toSet()
        if (references.any { ref -> ref !in allow && allow.none { it.startsWith("$ref.") } }) return false
        if (!Regex("\\b(?:const|let|var)\\s+vscode\\s*=\\s*require\\s*\\(\\s*['\"]vscode['\"]\\s*\\)").containsMatchIn(code)) return false
        if (!code.contains("vscode.commands.registerCommand")) return false
        return true
    }

    private fun normalizeEntryPath(raw: String): String? {
        val clean = raw.removePrefix("./")
        if (!safeRelativePath(clean)) return null
        return clean
    }

    private fun safeRelativePath(value: String): Boolean {
        if (value.isBlank() || value.startsWith('/') || value.contains('\\') || Regex("^[A-Za-z]:").containsMatchIn(value)) return false
        val segments = value.split('/')
        return segments.all { it.isNotBlank() && it != "." && it != ".." && it.none { c -> c.code < 0x20 } }
    }

    private fun versionParts(value: String): List<Int> = Regex("\\d+").findAll(value).take(3).map { it.value.toIntOrNull() ?: 0 }.toList()
    private fun compareVersions(left: String, right: String): Int {
        val a = versionParts(left); val b = versionParts(right)
        for (i in 0..2) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference.compareTo(0)
        }
        return 0
    }

    private fun extensionKey(id: String, version: String): String = sha256("$id@$version".toByteArray(Charsets.UTF_8)).take(24)
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun segment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    private fun candidatesRoot(filesDir: File) = File(filesDir, "vscode-extensions/candidates")
    private fun installedRoot(filesDir: File) = File(filesDir, "vscode-extensions/codespace-installed")

    private val ID_PATTERN = Regex("^[A-Za-z0-9_-]+\\.[A-Za-z0-9._-]+$")
    private val NAMESPACE_PATTERN = Regex("^[A-Za-z0-9_-]+$")
    private val NAME_PATTERN = Regex("^[A-Za-z0-9._-]+$")
    private val VERSION_PATTERN = Regex("^[A-Za-z0-9._+-]+$")
    private val KEY_PATTERN = Regex("^[a-f0-9]{24}$")
    private val INSTALLING_KEY_PATTERN = Regex("^[a-f0-9]{24}\\.installing$")
    private val COMMAND_PATTERN = Regex("^[\\w.-]{2,160}$")
    private val SUPPORTED_CONTRIBUTIONS = setOf("commands", "configuration", "views", "viewsContainers")
}
