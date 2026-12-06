package com.codespace.android

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

/**
 * Minimal, testable view of a workspace node. The Android SAF adapter is
 * SafWorkspaceSearchNode; this engine contains the search and resource policy.
 */
internal interface WorkspaceSearchNode {
    val name: String
    val isDirectory: Boolean
    val isFile: Boolean
    fun visitChildren(visitor: (WorkspaceSearchNode) -> Boolean)
    fun openInputStream(): InputStream?
}

internal data class WorkspaceSearchOptions(
    val caseSensitive: Boolean = false,
    val maxResults: Int = 60,
    val fileType: String? = null,
    val includeBinary: Boolean = false,
    val maxFilesScanned: Int = 300,
    val maxDirectoriesScanned: Int = 500,
    val maxEntriesVisited: Int = 3000,
    val maxDepth: Int = 20,
    val maxFileBytes: Long = 256L * 1024L,
    val maxTotalBytes: Long = 16L * 1024L * 1024L
) {
    init {
        require(maxResults in 1..200)
        require(maxFilesScanned > 0)
        require(maxDirectoriesScanned > 0)
        require(maxEntriesVisited > 0)
        require(maxDepth >= 0)
        require(maxFileBytes > 0L)
        require(maxTotalBytes > 0L)
    }
}

internal data class WorkspaceSearchResult(
    val matches: List<String>,
    val truncated: Boolean,
    val filesScanned: Int,
    val bytesScanned: Long,
    val directoriesScanned: Int,
    val entriesVisited: Int
)

/**
 * Bounded recursive text search for SAF-backed workspaces.
 *
 * The limits are enforced against bytes actually read from streams, not the
 * provider's reported DocumentFile.length(), which may be stale or unknown.
 */
internal object WorkspaceContentSearch {
    private const val READ_BUFFER_SIZE = 8 * 1024
    private val excludedDirectories = setOf(
        ".git", "node_modules", ".gradle", ".agent", "build", "dist", "target", ".next"
    )
    private val binaryExtensions = listOf(
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".pdf", ".zip", ".7z",
        ".exe", ".dll", ".so", ".apk", ".mp3", ".mp4", ".gguf", ".bin"
    )

    private data class BoundedRead(val bytes: ByteArray, val hitLimit: Boolean, val failed: Boolean)

    fun search(
        root: WorkspaceSearchNode,
        rawQuery: String,
        options: WorkspaceSearchOptions = WorkspaceSearchOptions()
    ): WorkspaceSearchResult {
        val trimmedQuery = rawQuery.trim()
        require(trimmedQuery.isNotEmpty() && trimmedQuery.length <= 200) { "Invalid search query" }
        val query = if (options.caseSensitive) trimmedQuery else trimmedQuery.lowercase(Locale.ROOT)
        val requestedType = options.fileType?.trim()?.takeIf { it.isNotEmpty() }

        val matches = ArrayList<String>(minOf(options.maxResults, 60))
        var filesScanned = 0
        var bytesScanned = 0L
        var directoriesScanned = 0
        var entriesVisited = 0
        var truncated = false
        var stopped = false

        fun walk(folder: WorkspaceSearchNode, prefix: String, depth: Int) {
            if (stopped) return
            if (depth > options.maxDepth) {
                truncated = true
                return
            }
            if (directoriesScanned >= options.maxDirectoriesScanned) {
                truncated = true
                stopped = true
                return
            }

            directoriesScanned++
            try {
                folder.visitChildren { child ->
                    if (stopped) return@visitChildren false
                    if (entriesVisited >= options.maxEntriesVisited) {
                        truncated = true
                        stopped = true
                        return@visitChildren false
                    }
                    entriesVisited++

                    val name = child.name
                    if (name.isBlank() || name.startsWith(".")) return@visitChildren true
                    val relativePath = if (prefix.isEmpty()) name else "$prefix/$name"

                    if (child.isDirectory) {
                        if (name.lowercase(Locale.ROOT) in excludedDirectories) return@visitChildren true
                        if (depth >= options.maxDepth) {
                            truncated = true
                            return@visitChildren true
                        }
                        walk(child, relativePath, depth + 1)
                        return@visitChildren !stopped
                    }
                    if (!child.isFile) return@visitChildren true
                    if (requestedType != null && !name.endsWith(requestedType, ignoreCase = true)) {
                        return@visitChildren true
                    }

                    val lowerName = name.lowercase(Locale.ROOT)
                    if (!options.includeBinary && binaryExtensions.any { lowerName.endsWith(it) }) {
                        return@visitChildren true
                    }

                    if (filesScanned >= options.maxFilesScanned) {
                        truncated = true
                        stopped = true
                        return@visitChildren false
                    }
                    val remainingBytes = options.maxTotalBytes - bytesScanned
                    if (remainingBytes <= 0L) {
                        truncated = true
                        stopped = true
                        return@visitChildren false
                    }

                    filesScanned++
                    val stream = try {
                        child.openInputStream()
                    } catch (_: Exception) {
                        null
                    }
                    if (stream == null) {
                        truncated = true
                        return@visitChildren true
                    }
                    var read = readBounded(stream, minOf(options.maxFileBytes, remainingBytes))
                    try {
                        stream.close()
                    } catch (_: Exception) {
                        read = read.copy(failed = true)
                    }
                    bytesScanned += read.bytes.size.toLong()
                    if (read.hitLimit || read.failed) truncated = true
                    if (!options.includeBinary && read.bytes.any { it == 0.toByte() }) {
                        if (bytesScanned >= options.maxTotalBytes) {
                            truncated = true
                            stopped = true
                            return@visitChildren false
                        }
                        return@visitChildren true
                    }

                    val content = String(read.bytes, Charsets.UTF_8)
                    var lineNumber = 0
                    var start = 0
                    while (start <= content.length) {
                        val newline = content.indexOf('\n', start)
                        val end = if (newline >= 0) newline else content.length
                        val line = content.substring(start, end)
                        lineNumber++
                        val haystack = if (options.caseSensitive) line else line.lowercase(Locale.ROOT)
                        if (haystack.contains(query)) {
                            matches.add("$relativePath:$lineNumber: ${line.trim().take(200)}")
                            if (matches.size >= options.maxResults) {
                                truncated = true
                                stopped = true
                                return@visitChildren false
                            }
                        }
                        if (newline < 0) break
                        start = newline + 1
                    }

                    // Never begin another file after the aggregate byte budget is consumed.
                    if (bytesScanned >= options.maxTotalBytes) {
                        truncated = true
                        stopped = true
                        return@visitChildren false
                    }
                    true
                }
            } catch (_: Exception) {
                truncated = true
            }
        }

        walk(root, "", 0)
        return WorkspaceSearchResult(
            matches = matches,
            truncated = truncated || stopped,
            filesScanned = filesScanned,
            bytesScanned = bytesScanned,
            directoriesScanned = directoriesScanned,
            entriesVisited = entriesVisited
        )
    }

    /** Reads no more than [limit] bytes and preserves partial bytes on stream failure. */
    private fun readBounded(input: InputStream, limit: Long): BoundedRead {
        val output = ByteArrayOutputStream(minOf(limit, READ_BUFFER_SIZE.toLong()).toInt())
        val buffer = ByteArray(READ_BUFFER_SIZE)
        var reachedEnd = false
        var failed = false

        try {
            while (output.size().toLong() < limit) {
                val remaining = (limit - output.size().toLong()).coerceAtMost(buffer.size.toLong()).toInt()
                val count = input.read(buffer, 0, remaining)
                when {
                    count < 0 -> {
                        reachedEnd = true
                        break
                    }
                    count == 0 -> {
                        val single = input.read()
                        if (single < 0) {
                            reachedEnd = true
                            break
                        }
                        output.write(single)
                    }
                    else -> output.write(buffer, 0, count)
                }
            }
        } catch (_: Exception) {
            // Keep the bytes already consumed so failures cannot evade the aggregate budget.
            failed = true
        }

        // A stream that exactly fills its allowance may have more content. Do
        // not read a probe byte: it would exceed the per-file/aggregate budget.
        return BoundedRead(
            bytes = output.toByteArray(),
            hitLimit = !reachedEnd && !failed && output.size().toLong() >= limit,
            failed = failed
        )
    }
}
