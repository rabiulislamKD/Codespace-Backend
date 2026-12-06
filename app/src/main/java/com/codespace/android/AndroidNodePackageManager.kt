package com.codespace.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream

/**
 * A deliberately constrained npm-registry installer for Android Local.
 * It resolves registry packages and their regular/optional dependencies,
 * validates the registry's integrity metadata, and extracts only regular
 * files/directories into the app-private workspace. Lifecycle scripts, git,
 * URL, workspace and local-file dependencies are never executed or accepted.
 */
object AndroidNodePackageManager {
    private const val REGISTRY = "https://registry.npmjs.org/"
    private const val MAX_SPECS = 12
    private const val MAX_PACKAGES = 250
    private const val MAX_DEPTH = 12
    private const val MAX_METADATA = 12L * 1024L * 1024L
    private const val MAX_TARBALL = 32L * 1024L * 1024L
    private const val MAX_UNPACKED = 80L * 1024L * 1024L
    private const val MAX_TOTAL_UNPACKED = 220L * 1024L * 1024L
    private const val MAX_WORKSPACE = 250L * 1024L * 1024L
    private const val MAX_FILES = 12_000
    private val packageNamePattern = Regex("^(?:@[A-Za-z0-9._-]+/)?[A-Za-z0-9][A-Za-z0-9._-]*$")

    private data class SemVer(val major: Long, val minor: Long, val patch: Long, val prerelease: String = "") : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)
            if (prerelease.isEmpty() && other.prerelease.isNotEmpty()) return 1
            if (prerelease.isNotEmpty() && other.prerelease.isEmpty()) return -1
            return comparePrereleaseIdentifiers(prerelease, other.prerelease)
        }
        override fun toString() = "$major.$minor.$patch" + if (prerelease.isEmpty()) "" else "-$prerelease"
    }

    /** SemVer 2.0 prerelease ordering (alpha.10 sorts after alpha.2). */
    private fun comparePrereleaseIdentifiers(left: String, right: String): Int {
        if (left == right) return 0
        val a = left.split('.')
        val b = right.split('.')
        for (index in 0 until minOf(a.size, b.size)) {
            val x = a[index]
            val y = b[index]
            val xNumeric = x.all { it in '0'..'9' }
            val yNumeric = y.all { it in '0'..'9' }
            val comparison = when {
                xNumeric && yNumeric -> {
                    val nx = x.trimStart('0').ifEmpty { "0" }
                    val ny = y.trimStart('0').ifEmpty { "0" }
                    if (nx.length != ny.length) nx.length.compareTo(ny.length) else nx.compareTo(ny)
                }
                xNumeric != yNumeric -> if (xNumeric) -1 else 1
                else -> x.compareTo(y)
            }
            if (comparison != 0) return comparison
        }
        return a.size.compareTo(b.size)
    }

    private data class Budget(var packages: Int = 0, var unpacked: Long = 0L, var files: Int = 0, val existingBytes: Long = 0L)

    @Synchronized
    fun status(root: File): JSONObject {
        val modules = safeChild(root, "node_modules")
        val packageJson = File(root, "package.json")
        val lock = File(root, "package-lock.json")
        return JSONObject().put("available", root.isDirectory).put("root", root.canonicalPath)
            .put("nodeModules", modules.isDirectory).put("packageJson", packageJson.isFile)
            .put("lockfile", lock.isFile).put("packageCount", listInstalled(root).length())
            .put("scripts", "disabled").put("registry", REGISTRY)
    }

    @Synchronized
    fun list(root: File): JSONObject = JSONObject().put("packages", listInstalled(root)).put("count", listInstalled(root).length())

    @Synchronized
    fun install(root: File, specs: List<String>): JSONObject {
        val project = root.canonicalFile
        require(project.isDirectory) { "Local project folder does not exist" }
        require(specs.isNotEmpty() && specs.size <= MAX_SPECS) { "Install between 1 and $MAX_SPECS packages at a time" }
        require(specs.all { it.length in 1..180 && !it.contains('\u0000') }) { "Invalid package specification" }
        val parsed = specs.map { parseSpec(it) }
        require(parsed.map { it.first }.distinct().size == parsed.size) { "A package can only appear once in an install request" }
        val packageJson = readProjectPackage(project)
        val modulesCandidate = File(project, "node_modules")
        ensureNoSymlinkComponents(project, modulesCandidate)
        val modulesRoot = safeChild(project, "node_modules").apply { mkdirs() }
        val budget = Budget(existingBytes = workspaceBytes(project))
        require(budget.existingBytes < MAX_WORKSPACE) { "Local project already uses the 250 MB workspace limit" }
        val lockEntries = linkedMapOf<String, JSONObject>()
        val directDependencies = packageJson.optJSONObject("dependencies") ?: JSONObject()
        val installed = JSONArray()
        val installedNames = mutableListOf<String>()
        val failures = JSONArray()
        parsed.forEach { (name, range) ->
            try {
                val record = installOne(project, modulesRoot, name, range, "node_modules/$name", 0, emptyMap(), false, budget, lockEntries)
                directDependencies.put(name, range)
                installedNames.add(name)
                installed.put(record)
            } catch (e: Exception) {
                failures.put(JSONObject().put("name", name).put("range", range).put("error", (e.message ?: "Install failed").take(700)))
            }
        }
        if (installed.length() == 0) {
            return JSONObject().put("installed", installed).put("failed", failures).put("count", 0)
                .put("message", "No packages were installed; check the package names and registry connection.")
        }
        packageJson.put("dependencies", directDependencies)
        atomicWrite(File(project, "package.json"), packageJson.toString(2) + "\n")
        val lockFile = File(project, "package-lock.json")
        val lock = if (lockFile.isFile && lockFile.length() <= 12L * 1024L * 1024L) {
            runCatching { JSONObject(lockFile.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
        } else JSONObject()
        val packageMap = lock.optJSONObject("packages") ?: JSONObject()
        installedNames.forEach { installedName ->
            val prefix = "node_modules/$installedName"
            packageMap.keys().asSequence().filter { it == prefix || it.startsWith("$prefix/") }.toList().forEach { packageMap.remove(it) }
        }
        packageMap.put("", JSONObject().put("name", packageJson.optString("name", "codespace-local-project"))
            .put("version", packageJson.optString("version", "1.0.0")).put("dependencies", directDependencies))
        lockEntries.forEach { (path, value) -> packageMap.put(path, value) }
        lock.put("name", packageJson.optString("name", "codespace-local-project"))
            .put("version", packageJson.optString("version", "1.0.0"))
            .put("lockfileVersion", 3).put("requires", true).put("packages", packageMap)
        atomicWrite(lockFile, lock.toString(2) + "\n")
        return JSONObject().put("installed", installed).put("failed", failures).put("count", installed.length())
            .put("packageCount", budget.packages).put("unpackedBytes", budget.unpacked)
            .put("scriptsRun", false).put("lockfile", true)
    }

    @Synchronized
    fun remove(root: File, rawName: String): JSONObject {
        val name = validateName(rawName)
        val project = root.canonicalFile
        ensureNoSymlinkComponents(project, File(project, "node_modules"))
        val unresolvedTarget = packagePath(safeChild(project, "node_modules"), name).absoluteFile
        ensureNoSymlinkComponents(project, unresolvedTarget)
        val target = unresolvedTarget.canonicalFile
        require(target.path.startsWith(File(project, "node_modules").canonicalPath + File.separator)) { "Package path escapes node_modules" }
        require(target.exists() && target.isDirectory) { "Package is not installed: $name" }
        require(target.deleteRecursively()) { "Could not remove installed package" }
        val packageJson = readProjectPackage(project)
        packageJson.optJSONObject("dependencies")?.remove(name)
        atomicWrite(File(project, "package.json"), packageJson.toString(2) + "\n")
        val lockFile = File(project, "package-lock.json")
        if (lockFile.isFile && lockFile.length() <= 12L * 1024L * 1024L) {
            val lock = runCatching { JSONObject(lockFile.readText(Charsets.UTF_8)) }.getOrNull()
            val packages = lock?.optJSONObject("packages")
            if (packages != null) {
                val prefix = "node_modules/$name"
                val keys = packages.keys().asSequence().filter { it == prefix || it.startsWith("$prefix/") }.toList()
                keys.forEach { packages.remove(it) }
                packages.optJSONObject("")?.optJSONObject("dependencies")?.remove(name)
                atomicWrite(lockFile, lock.toString(2) + "\n")
            }
        }
        return JSONObject().put("removed", name).put("path", target.absolutePath)
    }

    private fun installOne(
        root: File, destinationParent: File, nameRaw: String, range: String, relativePath: String,
        depth: Int, ancestry: Map<String, SemVer>, optional: Boolean, budget: Budget,
        lockEntries: MutableMap<String, JSONObject>
    ): JSONObject {
        val name = validateName(nameRaw)
        require(depth <= MAX_DEPTH) { "Dependency nesting exceeds $MAX_DEPTH levels" }
        if (budget.packages >= MAX_PACKAGES) throw IllegalArgumentException("Dependency tree exceeds $MAX_PACKAGES packages")
        val metadata = fetchMetadata(name)
        val versionName = resolveVersion(metadata, range)
        val version = metadata.optJSONObject("versions")?.optJSONObject(versionName)
            ?: throw IllegalStateException("Registry metadata is missing $name@$versionName")
        val parsedVersion = parseVersion(versionName) ?: throw IllegalArgumentException("Invalid package version: $versionName")
        if (ancestry[name]?.let { satisfies(parsedVersion, it.toString()) } == true) {
            return JSONObject().put("name", name).put("version", versionName).put("reusedAncestor", true)
        }
        val unresolvedTarget = packagePath(destinationParent, name).absoluteFile
        ensureNoSymlinkComponents(root, unresolvedTarget)
        val packageTarget = unresolvedTarget.canonicalFile
        val allowedRoot = root.canonicalPath + File.separator
        require(packageTarget.path.startsWith(allowedRoot)) { "Package destination escaped the project workspace" }
        val staging = File(packageTarget.parentFile, ".${packageTarget.name}.codespace-${UUID.randomUUID()}.tmp")
        val backup = File(packageTarget.parentFile, ".${packageTarget.name}.codespace-backup")
        staging.deleteRecursively(); staging.mkdirs()
        val dist = version.optJSONObject("dist") ?: throw IllegalArgumentException("Registry package has no distribution metadata")
        val tarball = dist.optString("tarball", "")
        val expectedIntegrity = dist.optString("integrity", "")
        val expectedSha1 = dist.optString("shasum", "")
        require(expectedIntegrity.startsWith("sha512-") || expectedSha1.matches(Regex("^[a-fA-F0-9]{40}$"))) {
            "Registry did not provide a supported package integrity hash"
        }
        val download = try { downloadTarball(tarball, expectedIntegrity, expectedSha1, staging.parentFile) }
            catch (e: Exception) { staging.deleteRecursively(); throw e }
        var activated = false
        val priorPackages = budget.packages
        val priorUnpacked = budget.unpacked
        val priorFiles = budget.files
        val priorLockEntries = LinkedHashMap(lockEntries)
        try {
            val extractedBytes = extractTarball(download, staging, budget)
            require(budget.existingBytes + budget.unpacked + extractedBytes <= MAX_WORKSPACE) { "Package installation would exceed the 250 MB Local workspace limit" }
            val manifest = File(staging, "package.json")
            require(manifest.isFile && manifest.length() <= 1_000_000) { "Package archive does not contain a valid package.json" }
            val installedManifest = JSONObject(manifest.readText(Charsets.UTF_8))
            require(installedManifest.optString("name") == name && installedManifest.optString("version") == versionName) {
                "Package archive identity does not match the verified registry metadata"
            }
            val os = installedManifest.optJSONArray("os")
            if (os != null && os.length() > 0) {
                val declaredOs = os.toListStrings()
                val excluded = declaredOs.any { it == "!android" }
                val positive = declaredOs.filterNot { it.startsWith("!") }
                if (excluded || (positive.isNotEmpty() && "android" !in positive && "any" !in positive)) {
                    throw IllegalArgumentException("$name@$versionName does not declare Android as a supported operating system")
                }
            }
            val cpu = installedManifest.optJSONArray("cpu")
            if (cpu != null && cpu.length() > 0) {
                val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull()?.lowercase(Locale.ROOT)
                val supported = when {
                    abi == "arm64-v8a" -> setOf("arm64")
                    abi == "x86_64" -> setOf("x64")
                    else -> emptySet()
                }
                require(supported.isNotEmpty()) { "The current Android CPU ABI is not supported by the package installer" }
                val declared = cpu.toListStrings()
                if (declared.none { it == "any" || it in supported }) throw IllegalArgumentException("$name@$versionName does not support this Android CPU architecture")
            }
            if (backup.exists()) backup.deleteRecursively()
            if (packageTarget.exists()) require(packageTarget.renameTo(backup)) { "Could not preserve the previously installed $name package" }
            packageTarget.parentFile?.mkdirs()
            if (!staging.renameTo(packageTarget)) {
                if (backup.exists()) backup.renameTo(packageTarget)
                throw IllegalStateException("Could not activate installed package $name")
            }
            activated = true
            budget.packages++
            budget.unpacked += extractedBytes
            require(budget.unpacked <= MAX_TOTAL_UNPACKED) { "Dependency tree expands beyond 220 MB" }
            val lockRecord = JSONObject().put("version", versionName).put("resolved", tarball)
                .put("integrity", expectedIntegrity.ifBlank { "sha1-$expectedSha1" })
                .put("scriptsDisabled", true).put("optional", optional)
            lockEntries[relativePath] = lockRecord
            val nextAncestry = ancestry + (name to parsedVersion)
            val dependencyDir = File(packageTarget, "node_modules")
            val dependencies = installedManifest.optJSONObject("dependencies") ?: JSONObject()
            val depNames = dependencies.keys().asSequence().toList().sorted()
            for (depName in depNames) {
                val depRange = dependencies.optString(depName, "")
                try {
                    installOne(root, dependencyDir, depName, depRange, "$relativePath/node_modules/$depName", depth + 1, nextAncestry, false, budget, lockEntries)
                } catch (e: Exception) {
                    throw IllegalStateException("Dependency $depName ($depRange) required by $name@$versionName failed: ${e.message}", e)
                }
            }
            val optionalDependencies = installedManifest.optJSONObject("optionalDependencies") ?: JSONObject()
            val optionalNames = optionalDependencies.keys().asSequence().filter { it !in depNames }.toList().sorted()
            val optionalFailures = JSONArray()
            for (depName in optionalNames) {
                val depRange = optionalDependencies.optString(depName, "")
                try {
                    installOne(root, dependencyDir, depName, depRange, "$relativePath/node_modules/$depName", depth + 1, nextAncestry, true, budget, lockEntries)
                } catch (e: Exception) {
                    optionalFailures.put(JSONObject().put("name", depName).put("error", (e.message ?: "Optional dependency failed").take(500)))
                }
            }
            // Peer dependencies are deliberately not auto-installed. npm's full peer-conflict
            // solver is outside this bounded Android installer; users can add peers explicitly.
            backup.deleteRecursively()
            val result = JSONObject().put("name", name).put("version", versionName).put("path", packageTarget.absolutePath)
                .put("dependencies", dependencies.length()).put("optionalFailures", optionalFailures.length())
            if (optionalFailures.length() > 0) result.put("optionalWarnings", optionalFailures)
            return result
        } catch (e: Exception) {
            if (activated) {
                packageTarget.deleteRecursively()
                if (backup.exists()) backup.renameTo(packageTarget)
            }
            budget.packages = priorPackages
            budget.unpacked = priorUnpacked
            budget.files = priorFiles
            lockEntries.clear(); lockEntries.putAll(priorLockEntries)
            throw e
        } finally {
            download.delete()
            staging.deleteRecursively()
        }
    }

    private fun fetchMetadata(name: String): JSONObject {
        val encoded = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val url = URL(REGISTRY + encoded)
        require(url.protocol == "https" && url.host == "registry.npmjs.org") { "Only the official HTTPS npm registry is supported" }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000; connection.readTimeout = 25_000; connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/vnd.npm.install-v1+json, application/json;q=0.8")
            connection.setRequestProperty("User-Agent", "CodeSpace-Android-Node-Package-Manager/3.18.4")
            val code = connection.responseCode
            if (code == 404) throw IllegalArgumentException("Package not found in npm registry: $name")
            require(code == 200) { "npm registry returned HTTP $code for $name" }
            val bytes = readBounded(connection.inputStream, MAX_METADATA)
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally { connection.disconnect() }
    }

    private fun downloadTarball(rawUrl: String, integrity: String, sha1: String, tempParent: File): File {
        val url = URL(rawUrl)
        require(url.protocol == "https" && url.host == "registry.npmjs.org" && url.userInfo == null && (url.port == -1 || url.port == 443)) {
            "Package tarballs must be hosted on registry.npmjs.org over HTTPS"
        }
        val connection = url.openConnection() as HttpURLConnection
        val output = File(tempParent, ".codespace-npm-${UUID.randomUUID()}.tgz")
        try {
            connection.connectTimeout = 15_000; connection.readTimeout = 45_000; connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "CodeSpace-Android-Node-Package-Manager/3.18.4")
            require(connection.responseCode == 200) { "npm package download returned HTTP ${connection.responseCode}" }
            val declared = connection.contentLengthLong
            require(declared <= MAX_TARBALL || declared < 0) { "Package tarball exceeds 32 MB" }
            val sha512Digest = MessageDigest.getInstance("SHA-512")
            val sha1Digest = MessageDigest.getInstance("SHA-1")
            var total = 0L
            connection.inputStream.use { input -> FileOutputStream(output).use { out ->
                val buffer = ByteArray(64 * 1024); var n: Int
                while (input.read(buffer).also { n = it } > 0) {
                    total += n; require(total <= MAX_TARBALL) { "Package tarball exceeds 32 MB" }
                    sha512Digest.update(buffer, 0, n); sha1Digest.update(buffer, 0, n); out.write(buffer, 0, n)
                }
            } }
            if (integrity.startsWith("sha512-")) {
                val expected = runCatching { Base64.getDecoder().decode(integrity.removePrefix("sha512-")) }.getOrElse { throw IllegalArgumentException("Invalid SHA-512 integrity value") }
                require(MessageDigest.isEqual(sha512Digest.digest(), expected)) { "Package SHA-512 integrity verification failed" }
            } else {
                val actual = sha1Digest.digest().joinToString("") { "%02x".format(it) }
                require(actual.equals(sha1, true)) { "Package SHA-1 integrity verification failed" }
            }
            return output
        } catch (e: Exception) {
            output.delete(); throw e
        } finally { connection.disconnect() }
    }

    private fun extractTarball(archive: File, destination: File, budget: Budget): Long {
        var total = 0L; var entries = 0; var pendingLongName: String? = null; var pendingPaxPath: String? = null
        GZIPInputStream(BufferedInputStream(FileInputStream(archive), 64 * 1024)).use { gzip ->
            val header = ByteArray(512)
            while (readFullyOrEof(gzip, header)) {
                if (header.all { it == 0.toByte() }) break
                entries++; require(entries <= MAX_FILES) { "Package contains too many archive entries" }
                val name = tarString(header, 0, 100)
                val prefix = tarString(header, 345, 155)
                var path = pendingPaxPath ?: pendingLongName ?: if (prefix.isNotBlank()) "$prefix/$name" else name
                pendingPaxPath = null; pendingLongName = null
                val size = tarOctal(header, 124, 12)
                val type = header[156].toInt().toChar()
                require(size in 0..MAX_UNPACKED) { "Invalid or oversized tar entry" }
                if (type == 'x' || type == 'g' || type == 'L') {
                    require(size <= 1L * 1024L * 1024L) { "Package archive metadata entry exceeds 1 MB" }
                    val data = readExact(gzip, size.toInt())
                    if (type == 'L') pendingLongName = String(data, Charsets.UTF_8).trimEnd('\u0000', '\n')
                    else if (type == 'x') pendingPaxPath = parsePaxPath(data) ?: pendingPaxPath
                    skipPadding(gzip, size)
                    continue
                }
                path = path.removePrefix("./").removePrefix("package/").trimEnd('/')
                if (path.isNotEmpty()) require(path.split('/').all { it.length <= 255 }) { "Package archive filename segment exceeds 255 characters" }
                require(!path.endsWith(".node", true) && path != "binding.gyp") { "Native Node add-ons are not supported by the Android package installer" }
                if (path.isEmpty() || path == "package") { skipExact(gzip, size); skipPadding(gzip, size); continue }
                require(!path.startsWith('/') && !path.contains('\\') && !path.split('/').any { it == ".." || it.isBlank() }) { "Unsafe path in package archive" }
                val target = File(destination, path).canonicalFile
                require(target.path.startsWith(destination.canonicalPath + File.separator)) { "Archive path escapes the package directory" }
                when (type) {
                    '5' -> { target.mkdirs(); skipExact(gzip, size) }
                    '0', '\u0000', '7' -> {
                        require(size <= 20L * 1024L * 1024L) { "Package file exceeds 20 MB" }
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out ->
                            val buffer = ByteArray(32 * 1024); var remaining = size
                            while (remaining > 0) {
                                val n = gzip.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                if (n < 0) throw IllegalArgumentException("Truncated package archive")
                                out.write(buffer, 0, n); remaining -= n
                            }
                        }
                        total += size; budget.files++; require(budget.files <= MAX_FILES * 4) { "Dependency tree contains too many files" }
                    }
                    '1', '2' -> throw IllegalArgumentException("Package archive links are not supported for safety")
                    else -> throw IllegalArgumentException("Unsupported special file in package archive")
                }
                skipPadding(gzip, size)
                require(total <= MAX_UNPACKED) { "Package expands beyond 80 MB" }
            }
        }
        require(total > 0) { "Package archive is empty" }
        require(budget.unpacked + total <= MAX_TOTAL_UNPACKED) { "Dependency tree expands beyond 220 MB" }
        return total
    }

    private fun parsePaxPath(bytes: ByteArray): String? {
        val text = String(bytes, Charsets.UTF_8); val match = Regex("(?:^|\\n)\\d+ path=([^\\n]+)").find(text)
        return match?.groupValues?.get(1)
    }

    private fun skipPadding(input: InputStream, size: Long) { val padding = (512 - (size % 512)) % 512; skipExact(input, padding) }
    private fun skipExact(input: InputStream, size: Long) { var left = size; while (left > 0) { val n = input.skip(left); if (n <= 0) { if (input.read() < 0) throw IllegalArgumentException("Truncated package archive"); left-- } else left -= n } }
    private fun readExact(input: InputStream, size: Int): ByteArray { val out = ByteArray(size); var offset = 0; while (offset < size) { val n = input.read(out, offset, size - offset); if (n < 0) throw IllegalArgumentException("Truncated package archive"); offset += n }; return out }
    private fun readFullyOrEof(input: InputStream, out: ByteArray): Boolean { var offset = 0; while (offset < out.size) { val n = input.read(out, offset, out.size - offset); if (n < 0) return offset == 0; offset += n }; return true }
    private fun tarString(bytes: ByteArray, offset: Int, length: Int): String { val end = (offset until offset + length).firstOrNull { bytes[it] == 0.toByte() } ?: offset + length; return String(bytes, offset, end - offset, Charsets.UTF_8) }
    private fun tarOctal(bytes: ByteArray, offset: Int, length: Int): Long { val raw = tarString(bytes, offset, length).trim().trim('\u0000', ' '); if (raw.isEmpty()) return 0L; require(raw.all { it in '0'..'7' }) { "Invalid tar size field" }; return raw.toLong(8) }

    private fun parseSpec(raw: String): Pair<String, String> {
        val spec = raw.trim()
        require(!spec.startsWith("-") && !spec.contains("://") && !spec.startsWith("git+") && !spec.startsWith("file:") && !spec.startsWith("workspace:") && !spec.startsWith("npm:")) {
            "Only public registry package names and semver ranges are supported"
        }
        val at = if (spec.startsWith("@")) spec.indexOf('@', spec.indexOf('/') + 1) else spec.lastIndexOf('@')
        val name = if (at > 0) spec.substring(0, at) else spec
        val range = if (at > 0) spec.substring(at + 1) else "latest"
        validateName(name)
        require(range.isNotBlank() && range.length <= 100 && !range.contains("  ")) { "Invalid package version range" }
        return name to range
    }

    private fun validateName(raw: String): String {
        val name = raw.trim()
        require(packageNamePattern.matches(name) && name.length <= 214 && name == name.lowercase(Locale.ROOT) && !name.split('/').any { it == "." || it == ".." }) { "Invalid npm package name: $raw" }
        if (name.startsWith("@")) require(name.count { it == '/' } == 1) { "Scoped packages must use @scope/name" }
        else require(!name.contains('/')) { "Unscoped package names cannot contain slashes" }
        return name
    }

    private fun resolveVersion(metadata: JSONObject, range: String): String {
        val tags = metadata.optJSONObject("dist-tags") ?: JSONObject()
        if (tags.has(range)) return tags.optString(range)
        val versions = metadata.optJSONObject("versions") ?: throw IllegalArgumentException("Registry returned no package versions")
        val candidates = versions.keys().asSequence().mapNotNull { version -> parseVersion(version)?.let { version to it } }.toList()
            .filter { (_, parsed) -> satisfies(parsed, range) }.sortedByDescending { it.second }
        return candidates.firstOrNull()?.first ?: throw IllegalArgumentException("No published version satisfies $range")
    }

    private fun parseVersion(raw: String): SemVer? {
        val match = Regex("^[v=]?(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$").matchEntire(raw) ?: return null
        val prerelease = match.groupValues[4]
        if (prerelease.isNotEmpty() && prerelease.split('.').any { id -> id.isEmpty() || (id.all { it in '0'..'9' } && id.length > 1 && id.startsWith('0')) }) return null
        return runCatching { SemVer(match.groupValues[1].toLong(), match.groupValues[2].toLong(), match.groupValues[3].toLong(), prerelease) }.getOrNull()
    }

    private fun satisfies(version: SemVer, rawRange: String): Boolean {
        val range = rawRange.trim()
        if (range.isBlank() || range == "*" || range.equals("x", true)) return version.prerelease.isEmpty()
        if (range.contains("||")) return range.split("||").any { satisfies(version, it) }
        if (range.any { it.isWhitespace() }) {
            val normalized = range.replace(Regex("(>=|<=|>|<)\\s+")) { it.groupValues[1] }.trim()
            return normalized.split(Regex("\\s+")).all { satisfies(version, it) }
        }
        if (range.startsWith("^") || range.startsWith("~")) {
            val baseRaw = range.substring(1).trim().removePrefix("v")
            val parts = baseRaw.split('.')
            if (parts.isEmpty() || parts.size > 3) return false
            val major = parts[0].toLongOrNull() ?: return false
            val minorToken = parts.getOrNull(1)
            val minor = minorToken?.takeUnless { it.equals("x", true) || it == "*" }?.toLongOrNull() ?: 0L
            val patchToken = parts.getOrNull(2)
            val patch = patchToken?.takeUnless { it.equals("x", true) || it == "*" }?.substringBefore('-')?.toLongOrNull() ?: 0L
            val lower = SemVer(major, minor, patch)
            val upper = if (range.startsWith("~")) {
                if (parts.size == 1 || minorToken == null || minorToken.equals("x", true) || minorToken == "*") SemVer(major + 1, 0, 0)
                else SemVer(major, minor + 1, 0)
            } else if (parts.size == 1 || minorToken == null || minorToken.equals("x", true) || minorToken == "*") {
                SemVer(major + 1, 0, 0)
            } else if (major > 0) {
                SemVer(major + 1, 0, 0)
            } else if (patchToken == null || patchToken.equals("x", true) || patchToken == "*") {
                SemVer(0, minor + 1, 0)
            } else if (minor > 0) {
                SemVer(0, minor + 1, 0)
            } else {
                SemVer(0, 0, patch + 1)
            }
            return version >= lower && version < upper && (version.prerelease.isEmpty() || baseRaw.contains('-'))
        }
        if (range.startsWith(">") || range.startsWith("<")) {
            val match = Regex("^(>=|<=|>|<)\\s*(.+)$").matchEntire(range) ?: return false
            val bound = parseVersion(match.groupValues[2]) ?: return false
            return when (match.groupValues[1]) { ">=" -> version >= bound; "<=" -> version <= bound; ">" -> version > bound; else -> version < bound }
        }
        val exact = parseVersion(range)
        if (exact != null) return version == exact
        if (!Regex("^(\\d+|x|\\*)?(?:\\.(\\d+|x|\\*))?(?:\\.(\\d+|x|\\*))?$").matches(range)) return false
        val tokens = range.split('.')
        if (tokens.isNotEmpty() && tokens[0] !in setOf("x", "*")) if (version.major != tokens[0].toLongOrNull()) return false
        if (tokens.size > 1 && tokens[1] !in setOf("x", "*")) if (version.minor != tokens[1].toLongOrNull()) return false
        if (tokens.size > 2 && tokens[2] !in setOf("x", "*")) if (version.patch != tokens[2].substringBefore('-').toLongOrNull()) return false
        return version.prerelease.isEmpty()
    }

    private fun readProjectPackage(root: File): JSONObject {
        val file = File(root, "package.json")
        if (!file.exists()) return JSONObject().put("name", "codespace-local-project").put("version", "1.0.0").put("private", true)
        require(file.isFile && file.length() <= 1_000_000) { "Project package.json exceeds 1 MB" }
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    private fun listInstalled(root: File): JSONArray {
        val out = JSONArray(); val modules = File(root, "node_modules")
        if (!modules.isDirectory || java.nio.file.Files.isSymbolicLink(modules.toPath())) return out
        val dirs = modules.listFiles()?.filter { it.isDirectory && !java.nio.file.Files.isSymbolicLink(it.toPath()) && it.name != ".bin" }?.sortedBy { it.name } ?: emptyList()
        dirs.forEach { item ->
            val scoped = if (item.name.startsWith("@")) item.listFiles()?.filter { it.isDirectory && !java.nio.file.Files.isSymbolicLink(it.toPath()) }?.sortedBy { it.name }?.map { File(item.name + "/" + it.name, "package.json") } ?: emptyList()
                else listOf(File(item, "package.json"))
            scoped.forEach { manifest -> if (manifest.isFile && manifest.length() <= 1_000_000) runCatching {
                val json = JSONObject(manifest.readText(Charsets.UTF_8)); out.put(JSONObject().put("name", json.optString("name"))
                    .put("version", json.optString("version")).put("description", json.optString("description").take(180)))
            } }
        }
        return out
    }

    private fun workspaceBytes(root: File): Long {
        var total = 0L; var files = 0
        val pending = java.util.ArrayDeque<File>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            if (java.nio.file.Files.isSymbolicLink(current.toPath())) continue
            if (current.isDirectory) current.listFiles()?.forEach { pending.add(it) }
            else if (current.isFile) {
                files++; require(files <= 120_000) { "Local workspace contains too many files to safely install packages" }
                total += current.length()
                if (total > MAX_WORKSPACE) return total
            }
        }
        return total
    }

    private fun ensureNoSymlinkComponents(root: File, target: File) {
        val base = root.canonicalFile.toPath().normalize()
        val candidate = target.absoluteFile.toPath().normalize()
        require(candidate.startsWith(base)) { "Path escapes the Local workspace" }
        var current = base
        val relative = base.relativize(candidate)
        for (segment in relative) {
            current = current.resolve(segment)
            require(!java.nio.file.Files.isSymbolicLink(current)) { "Package manager refuses symlink paths" }
        }
    }

    private fun safeChild(root: File, name: String): File {
        val canonicalRoot = root.canonicalFile
        val result = File(canonicalRoot, name).canonicalFile
        require(result.path.startsWith(canonicalRoot.path + File.separator)) { "Path escapes the project workspace" }
        return result
    }
    private fun packagePath(parent: File, name: String): File = File(parent, name)
    private fun atomicWrite(target: File, text: String) {
        target.parentFile?.mkdirs(); val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        try {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
    private fun readBounded(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream(); val buffer = ByteArray(32 * 1024); var total = 0L; var n: Int
        input.use { while (input.read(buffer).also { n = it } > 0) { total += n; require(total <= max) { "Registry metadata exceeds size limit" }; out.write(buffer, 0, n) } }
        return out.toByteArray()
    }
    private fun JSONArray.toListStrings(): List<String> = (0 until length()).mapNotNull { optString(it, null) }
}
