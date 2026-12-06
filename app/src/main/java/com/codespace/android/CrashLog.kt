package com.codespace.android

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Startup diagnostics for on-device builds: appends breadcrumbs and uncaught
 * exceptions to a plain text file in the shared Download folder so crashes can
 * be inspected without root or adb access.
 */
internal object CrashLog {
    private const val FILE_NAME = "codespace-diagnostics.txt"
    private val lock = Any()

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            write(app, "UNCAUGHT on ${thread.name}", stack.take(30000))
            previous?.uncaughtException(thread, error)
        }
    }

    fun write(context: Context, tag: String, message: String) {
        synchronized(lock) {
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            val line = "[$stamp] $tag: $message\n"
            runCatching { append(context, line) }
        }
    }

    private fun append(context: Context, text: String) {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val existing = runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(FILE_NAME),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) Uri.withAppendedPath(collection, cursor.getLong(0).toString()) else null
            }
        }.getOrNull()
        val uri = existing ?: resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.MediaColumns.RELATIVE_PATH, "Download")
        }) ?: return
        resolver.openOutputStream(uri, "wa")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }
}
