package com.codespace.android

import android.content.Context
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Narrow, approval-gated on-device build for CodeSpace's ARM64 Android PTY JNI library.
 * It deliberately accepts a project directory, not an arbitrary command or executable.
 * Termux must be able to access the direct shared-storage project path; app-private and SAF
 * mirror paths are rejected because they belong to a different Android UID/filesystem view.
 */
internal object AndroidTermuxNativePtyBuilder {
    private const val SOURCE_REL = "app/src/main/cpp/native-pty.cpp"
    private const val OUTPUT_REL = "app/src/main/termuxJniLibs/arm64-v8a"
    private const val MANIFEST_NAME = "codespace-pty-build.json"
    private const val SUCCESS_MARKER = "CODESPACE_PTY_BUILD_OK"
    private const val BUILD_TIMEOUT_MS = 180_000

    private val requiredSymbols = listOf(
        "Java_com_codespace_android_NativePty_startWithEnv",
        "Java_com_codespace_android_NativePty_read",
        "Java_com_codespace_android_NativePty_write",
        "Java_com_codespace_android_NativePty_resize",
        "Java_com_codespace_android_NativePty_waitForExit",
        "Java_com_codespace_android_NativePty_stop",
        "Java_com_codespace_android_NativePty_signal",
        "Java_com_codespace_android_NativePty_closeFd",
        "Java_com_codespace_android_NativePty_stopProcessGroup"
    )

    fun build(context: Context, projectRoot: File): JSONObject {
        require(Build.SUPPORTED_ABIS.any { it == "arm64-v8a" }) {
            "This on-device PTY build currently supports ARM64 (arm64-v8a) only."
        }
        require(AndroidOpenCodeRuntime.termuxInstalled(context)) {
            "Termux is not installed. Install Termux from its official F-Droid/GitHub distribution first."
        }
        require(AndroidOpenCodeRuntime.termuxPermissionGranted(context)) {
            "CodeSpace does not have Termux RUN_COMMAND permission. Grant it in Android Settings → Apps → CodeSpace → Permissions → Additional permissions."
        }

        val root = projectRoot.canonicalFile
        require(root.isDirectory && (root.path.startsWith("/storage/") || root.path.startsWith("/sdcard/"))) {
            "Termux PTY build requires a direct shared-storage project folder. App-private workspaces and SAF execution mirrors cannot be accessed by Termux."
        }
        require(AndroidOpenCodeRuntime.workspaceAccessible(context, root.path)) {
            "Termux cannot read and write this project folder. In Termux run termux-setup-storage, grant storage access, restart Termux, and select a shared-storage project folder."
        }

        val source = File(root, SOURCE_REL).canonicalFile
        require(source.isFile && source.path.startsWith(root.path + File.separator)) {
            "The opened folder is not a CodeSpace Android source project: $SOURCE_REL is missing."
        }
        require(File(root, "app/build.gradle").isFile &&
            (File(root, "settings.gradle").isFile || File(root, "settings.gradle.kts").isFile)) {
            "The selected source folder is missing the Android Gradle project files. Open the CodeSpace project root."
        }
        val sourceHashBefore = sha256(source)
        val script = buildScript(root.path, sourceHashBefore)
        val startedAt = SystemClock.elapsedRealtime()
        val result = AndroidOpenCodeRuntime.runTermuxCommand(
            context.applicationContext,
            AndroidOpenCodeRuntime.TERMUX_BASH_PATH,
            arrayOf("-lc", script),
            AndroidOpenCodeRuntime.TERMUX_HOME,
            BUILD_TIMEOUT_MS
        )
        val elapsedMs = SystemClock.elapsedRealtime() - startedAt
        if (result.state != AndroidOpenCodeRuntime.TermuxState.OK || result.exitCode != 0) {
            val detail = (result.stderr.ifBlank { result.stdout }).trim().take(1800)
            throw IllegalStateException(
                "Termux native PTY build failed (state=${result.state}, exit=${result.exitCode}). " +
                    detail.ifBlank { "No compiler output was returned. Check Termux notifications and allow-external-apps." }
            )
        }
        require(result.stdout.lineSequence().any { it.trim() == SUCCESS_MARKER }) {
            "Termux returned success without the PTY build verification marker; no library will be accepted."
        }
        require(sha256(source) == sourceHashBefore) {
            "The native PTY source changed during compilation. The generated library was not accepted."
        }

        val outputDir = File(root, OUTPUT_REL).canonicalFile
        require(outputDir.path.startsWith(root.path + File.separator)) {
            "The Termux PTY output folder resolves outside the opened CodeSpace project. Remove the output-directory symlink and retry."
        }
        val pty = File(outputDir, "libcodespace_pty.so")
        require(pty.isFile && pty.length() >= 4096 && isArm64Elf(pty)) {
            "The Termux build output is missing or is not a 64-bit ARM ELF library."
        }

        val compilerLine = result.stdout.lineSequence()
            .firstOrNull { it.startsWith("CS_PTY_COMPILER=") }
            ?.substringAfter('=')?.take(180).orEmpty()
        val neededLibraries = result.stdout.lineSequence()
            .firstOrNull { it.startsWith("CS_PTY_NEEDED=") }
            ?.substringAfter('=')?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
        val allowedNeededLibraries = setOf("libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so")
        require(neededLibraries.isNotEmpty() && "libc++_shared.so" !in neededLibraries &&
            neededLibraries.all { it in allowedNeededLibraries }) {
            "Termux PTY library has an unsupported dependency (including an unexpected C++ runtime dependency). The artifact was not accepted."
        }
        val manifest = JSONObject()
            .put("schema", 1)
            .put("abi", "arm64-v8a")
            .put("targetApi", 26)
            .put("source", SOURCE_REL)
            .put("sourceSha256", sourceHashBefore)
            .put("library", "libcodespace_pty.so")
            .put("librarySha256", sha256(pty))
            .put("requiredDynamicJniSymbols", JSONArray(requiredSymbols))
            .put("verifiedNeededLibraries", JSONArray(neededLibraries))
            .put("compiler", compilerLine)
            .put("verifier", "Termux llvm-nm --dynamic --defined-only plus llvm-readelf")
            .put("createdAtEpochMs", System.currentTimeMillis())
        val manifestFile = File(outputDir, MANIFEST_NAME)
        val manifestTemp = File(outputDir, "$MANIFEST_NAME.tmp")
        manifestTemp.writeText(manifest.toString(2), Charsets.UTF_8)
        if (!manifestTemp.renameTo(manifestFile)) {
            manifestTemp.copyTo(manifestFile, overwrite = true)
            manifestTemp.delete()
        }

        return JSONObject()
            .put("ok", true)
            .put("abi", "arm64-v8a")
            .put("targetApi", 26)
            .put("source", source.relativeTo(root).path)
            .put("library", pty.relativeTo(root).path)
            .put("manifest", manifestFile.relativeTo(root).path)
            .put("sourceSha256", sourceHashBefore)
            .put("librarySha256", sha256(pty))
            .put("compiler", compilerLine)
            .put("elapsedMs", elapsedMs)
            .put("nextStep", "Run the Android APK build; Gradle will validate the hashes and stage these exact ARM64 libraries.")
    }

    private fun buildScript(projectRoot: String, expectedSourceHash: String): String {
        val root = quote(projectRoot)
        val hash = quote(expectedSourceHash)
        val d = '$'
        val symbolChecks = requiredSymbols.joinToString("\n") { symbol ->
            "grep -F ${quote(symbol)} \"${d}WORK/exports.txt\" >/dev/null || fail ${quote("Missing JNI export: $symbol")}"
        }
        return """
            set -eu
            umask 022
            export LC_ALL=C
            ROOT=$root
            EXPECTED_SOURCE_SHA=$hash
            SRC="${d}ROOT/$SOURCE_REL"
            DEST="${d}ROOT/app/src/main/termuxJniLibs"
            FINAL="${d}DEST/arm64-v8a"
            WORK="${d}DEST/.arm64-v8a-build-${d}${d}"
            BACKUP="${d}DEST/.arm64-v8a-backup-${d}${d}"
            PREFIX=${d}{PREFIX:-}
            fail() { printf 'CS_PTY_BUILD_ERROR: %s\n' "${d}1" >&2; exit 40; }
            [ -n "${d}PREFIX" ] || fail 'Termux PREFIX is unavailable'
            CLANG="${d}PREFIX/bin/clang++"
            NM="${d}PREFIX/bin/llvm-nm"
            READELF="${d}PREFIX/bin/llvm-readelf"
            SHA="${d}PREFIX/bin/sha256sum"
            [ -x "${d}CLANG" ] || fail 'clang++ missing; in Termux install the official clang package'
            [ -x "${d}NM" ] || fail 'llvm-nm missing; in Termux install the official llvm package'
            [ -x "${d}READELF" ] || fail 'llvm-readelf missing; in Termux install the official llvm package'
            [ -x "${d}SHA" ] || SHA=${d}(command -v sha256sum || true)
            [ -n "${d}SHA" ] && [ -x "${d}SHA" ] || fail 'sha256sum is unavailable'
            [ -f "${d}PREFIX/include/jni.h" ] || fail 'Android NDK sysroot headers missing; install ndk-sysroot through Termux pkg'
            [ -f "${d}PREFIX/include/pty.h" ] || fail 'Android NDK pty.h missing; reinstall ndk-sysroot through Termux pkg'
            [ -f "${d}SRC" ] || fail 'native-pty.cpp is missing'
            SRC_PARENT=$(CDPATH= cd -- "$(dirname "${d}SRC")" && pwd -P) || fail 'cannot resolve native source folder'
            MAIN_DIR=$(CDPATH= cd -- "${d}SRC_PARENT/.." && pwd -P) || fail 'cannot resolve Android app source folder'
            mkdir -p "${d}DEST"
            DEST_PHYSICAL=$(CDPATH= cd -- "${d}DEST" && pwd -P) || fail 'cannot resolve PTY output folder'
            EXPECTED_DEST="${d}MAIN_DIR/termuxJniLibs"
            [ "${d}DEST_PHYSICAL" = "${d}EXPECTED_DEST" ] || fail 'PTY output folder resolves through a symlink outside its expected project location'
            ACTUAL_SOURCE_SHA=${d}("${d}SHA" "${d}SRC" | awk '{print ${d}1}')
            [ "${d}ACTUAL_SOURCE_SHA" = "${d}EXPECTED_SOURCE_SHA" ] || fail 'native-pty.cpp changed before compilation'
            rm -rf "${d}WORK" "${d}BACKUP"
            mkdir -p "${d}WORK"
            "${d}CLANG" --target=aarch64-linux-android26 -isystem "${d}PREFIX/include" -L"${d}PREFIX/lib" -std=c++20 -O2 -fPIC -shared -nostdlib++ -fno-exceptions -fno-rtti -Wl,--no-undefined -Wl,-soname,libcodespace_pty.so "${d}SRC" -o "${d}WORK/libcodespace_pty.so" || fail 'clang++ could not build the Android ARM64 PTY library without a shared C++ runtime'
            "${d}NM" --dynamic --defined-only "${d}WORK/libcodespace_pty.so" > "${d}WORK/exports.txt" || fail 'llvm-nm could not inspect PTY dynamic symbols'
            $symbolChecks
            "${d}READELF" -h "${d}WORK/libcodespace_pty.so" | grep -q 'Type:.*DYN' || fail 'compiler output is not a shared ELF object'
            "${d}READELF" -h "${d}WORK/libcodespace_pty.so" | grep -q 'Machine:.*AArch64' || fail 'compiler output is not AArch64'
            DYNAMIC=${d}("${d}READELF" -d "${d}WORK/libcodespace_pty.so") || fail 'llvm-readelf could not inspect PTY dependencies'
            if printf '%s\n' "${d}DYNAMIC" | grep -F 'Shared library: [libc++_shared.so]' >/dev/null; then
              fail 'PTY output unexpectedly depends on libc++_shared.so; the app runtime must remain untouched'
            fi
            chmod 0644 "${d}WORK/libcodespace_pty.so" || fail 'could not make the staged native library readable by Android Gradle'
            NEEDED=${d}(printf '%s\n' "${d}DYNAMIC" | awk -F'[][]' '/Shared library:/ { print ${d}2 }' | sort -u)
            printf '%s\n' "${d}NEEDED" | while IFS= read -r dep; do
              case "${d}dep" in
                libc.so|libm.so|libdl.so|liblog.so|libandroid.so) ;;
                *) printf 'CS_PTY_BUILD_ERROR: unsupported native dependency %s\n' "${d}dep" >&2; exit 41 ;;
              esac
            done
            ACTUAL_SOURCE_SHA_AFTER=${d}("${d}SHA" "${d}SRC" | awk '{print ${d}1}')
            [ "${d}ACTUAL_SOURCE_SHA_AFTER" = "${d}EXPECTED_SOURCE_SHA" ] || fail 'native-pty.cpp changed during compilation'
            if [ -d "${d}FINAL" ]; then mv "${d}FINAL" "${d}BACKUP" || fail 'could not preserve the previous PTY build'; fi
            if ! mv "${d}WORK" "${d}FINAL"; then
              [ ! -d "${d}BACKUP" ] || mv "${d}BACKUP" "${d}FINAL" || true
              fail 'could not atomically install the verified Termux build output'
            fi
            rm -rf "${d}BACKUP"
            printf 'CS_PTY_COMPILER=%s\n' "${d}("${d}CLANG" --version | head -n 1)"
            printf 'CS_PTY_NEEDED=%s\n' "${d}(printf '%s\n' "${d}NEEDED" | paste -sd, -)"
            printf '${SUCCESS_MARKER}\n'
        """.trimIndent()
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isArm64Elf(file: File): Boolean = try {
        RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(20)
            input.readFully(header)
            header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte() &&
                header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[4] == 2.toByte() && header[5] == 1.toByte() &&
                header[16] == 3.toByte() && header[17] == 0.toByte() &&
                ((header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)) == 183
        }
    } catch (_: Throwable) { false }
}
