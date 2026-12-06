package com.codespace.android

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File
import java.security.MessageDigest

/** Installs the build-time bundled Android/Bionic Bash runtime into app-private storage. */
internal object AndroidBashRuntime {
    private const val VERSION = "5.2.37-codespace1"
    private const val ASSET_ROOT = "codespace-runtime/bash"

    fun ensureInstalled(context: Context, filesDir: File): File? {
        val abi = Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" } ?: return null
        val assetDir = "$ASSET_ROOT/$abi"
        val targetDir = File(filesDir, "runtime/bash/$abi")
        val target = File(targetDir, "bash")
        val stamp = File(targetDir, ".version")
        return try {
            val expected = context.assets.open("$assetDir/bash.sha256").bufferedReader().use { it.readText().trim().lowercase() }
            if (!expected.matches(Regex("^[a-f0-9]{64}$"))) return null
            val validExisting = target.isFile && target.canExecute() && stamp.isFile && stamp.readText().trim() == VERSION && sha256(target) == expected
            if (!validExisting) {
                if (!targetDir.exists() && !targetDir.mkdirs()) return null
                val temp = File(targetDir, "bash.new")
                val stampTemp = File(targetDir, ".version.new")
                try {
                    context.assets.open("$assetDir/bash").use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (sha256(temp) != expected) return null
                    // Set permissions before publishing. POSIX rename replaces an existing
                    // file atomically because temp and target share the same app-private dir.
                    if (!temp.setExecutable(true, true) || !temp.canRead() || !temp.canExecute()) return null
                    stampTemp.writeText(VERSION)
                    Os.rename(temp.absolutePath, target.absolutePath)
                    Os.rename(stampTemp.absolutePath, stamp.absolutePath)
                } finally {
                    temp.delete()
                    stampTemp.delete()
                }
            }
            target.takeIf { it.isFile && it.canRead() && it.canExecute() }
        } catch (_: Exception) { null }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
