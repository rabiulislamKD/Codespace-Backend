package com.codespace.android

/** Builds a minimal environment for child tools without leaking ambient app-process variables. */
internal object AndroidChildProcessEnvironment {
    private val keyPattern = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")
    private val runtimeKeys = setOf(
        "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_STORAGE", "ANDROID_RUNTIME_ROOT",
        "ANDROID_TZDATA_ROOT", "EXTERNAL_STORAGE", "LD_LIBRARY_PATH"
    )
    private val trustedLibraryRoots = listOf(
        "/system/", "/system_ext/", "/apex/", "/vendor/", "/product/", "/odm/",
        "/data/user/0/com.codespace.android/"
    )

    /**
     * Clears ProcessBuilder's inherited environment, restores only validated Android loader
     * paths needed by native binaries, then adds the caller's explicit per-process variables.
     * LD_PRELOAD, proxy, Java/Node injection options and unrelated app variables are never copied.
     */
    fun configure(builder: ProcessBuilder, entries: Map<String, String>) {
        require(entries.size <= 64) { "Child process environment has too many variables" }
        var totalBytes = 0
        entries.forEach { (key, value) ->
            val upperKey = key.uppercase(java.util.Locale.ROOT)
            require(keyPattern.matches(key) && key !in runtimeKeys &&
                upperKey !in setOf("LD_PRELOAD", "LD_AUDIT", "LD_DEBUG", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "CLASSPATH") &&
                !upperKey.startsWith("LD_") && !upperKey.startsWith("DYLD_") && !upperKey.startsWith("ANDROID_")) {
                "Invalid or reserved child environment key: ${key.take(64)}"
            }
            val keyBytes = key.toByteArray(Charsets.UTF_8).size
            val valueBytes = value.toByteArray(Charsets.UTF_8).size
            require(valueBytes <= 8192 && !value.contains('\u0000') && !value.contains('\n') && !value.contains('\r')) {
                "Invalid child environment value for $key"
            }
            totalBytes += keyBytes + valueBytes + 2
            require(totalBytes <= 32 * 1024) { "Child process environment exceeds 32 KB" }
        }

        val environment = builder.environment()
        val preserved = linkedMapOf<String, String>()
        runtimeKeys.forEach { key ->
            val value = environment[key]?.takeIf { it.toByteArray(Charsets.UTF_8).size <= 8192 && !it.contains('\u0000') && !it.contains('\n') && !it.contains('\r') }
                ?: return@forEach
            when (key) {
                "LD_LIBRARY_PATH" -> {
                    val safe = value.split(':').filter(::isTrustedLibraryPath)
                    if (safe.isNotEmpty()) preserved[key] = safe.distinct().joinToString(":")
                }
                else -> if (isExpectedAndroidPath(key, value)) preserved[key] = value
            }
        }
        environment.clear()
        environment.putAll(preserved)
        environment.putAll(entries)
    }

    private fun isExpectedAndroidPath(key: String, value: String): Boolean {
        if (!isNormalizedAbsolutePath(value)) return false
        return when (key) {
            "ANDROID_ROOT" -> value == "/system"
            "ANDROID_DATA" -> value == "/data"
            "ANDROID_STORAGE" -> value == "/storage"
            "ANDROID_RUNTIME_ROOT" -> value == "/apex/com.android.runtime"
            "ANDROID_TZDATA_ROOT" -> value == "/apex/com.android.tzdata"
            "EXTERNAL_STORAGE" -> value == "/storage" || value.startsWith("/storage/")
            else -> false
        }
    }

    private fun isTrustedLibraryPath(value: String): Boolean =
        isNormalizedAbsolutePath(value) && (
            trustedLibraryRoots.any { value.startsWith(it) } ||
                (value.startsWith("/data/app/") && value.contains("/com.codespace.android"))
            )

    private fun isNormalizedAbsolutePath(value: String): Boolean =
        value.startsWith("/") && value.toByteArray(Charsets.UTF_8).size <= 4096 &&
            value.removePrefix("/").split('/').none { it == "." || it == ".." || it.isEmpty() }
}
