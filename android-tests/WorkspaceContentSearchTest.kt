package com.codespace.android

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

private data class FakeSafDocument(
    val id: String,
    val name: String,
    val mimeType: String?,
    val content: ByteArray? = null
)

private class FakeSafCursor(private val rows: List<FakeSafDocument>) : Cursor {
    private var position = -1
    var moveCalls = 0
        private set
    var closed = false
        private set

    override fun getColumnIndex(columnName: String): Int = when (columnName) {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID -> 0
        DocumentsContract.Document.COLUMN_DISPLAY_NAME -> 1
        DocumentsContract.Document.COLUMN_MIME_TYPE -> 2
        else -> -1
    }

    override fun moveToNext(): Boolean {
        moveCalls++
        position++
        return position < rows.size
    }

    override fun getString(columnIndex: Int): String? {
        val row = rows[position]
        return when (columnIndex) {
            0 -> row.id
            1 -> row.name
            2 -> row.mimeType
            else -> null
        }
    }

    override fun close() { closed = true }
}

private class FakeSafResolver : ContentResolver() {
    val directories = mutableMapOf<String, List<FakeSafDocument>>()
    val fileContents = mutableMapOf<String, ByteArray>()
    val openedDocumentIds = mutableListOf<String>()
    var lastCursor: FakeSafCursor? = null
        private set

    override fun query(
        uri: Uri,
        projection: Array<String>,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor {
        val id = uri.value.substringAfterLast(":")
        val cursor = FakeSafCursor(directories[id] ?: emptyList())
        lastCursor = cursor
        return cursor
    }

    override fun openInputStream(uri: Uri): InputStream? {
        val id = uri.value.substringAfterLast(":")
        openedDocumentIds.add(id)
        return fileContents[id]?.let(::ByteArrayInputStream)
    }
}

private fun safDocumentNode(resolver: FakeSafResolver, treeUri: Uri, document: FakeSafDocument) =
    SafWorkspaceSearchNode(
        contentResolver = resolver,
        treeUri = treeUri,
        documentId = document.id,
        name = document.name,
        mimeType = document.mimeType
    )

private class MemorySearchNode(
    override val name: String,
    override val isDirectory: Boolean = false,
    private val bytes: ByteArray = ByteArray(0),
    private val children: List<WorkspaceSearchNode> = emptyList(),
    private val failListing: Boolean = false,
    private val failOpen: Boolean = false
) : WorkspaceSearchNode {
    override val isFile: Boolean
        get() = !isDirectory

    override fun visitChildren(visitor: (WorkspaceSearchNode) -> Boolean) {
        if (failListing) throw IOException("simulated SAF directory failure")
        for (child in children) if (!visitor(child)) break
    }

    override fun openInputStream() = if (failOpen) {
        throw IOException("simulated SAF stream failure")
    } else if (isFile) {
        ByteArrayInputStream(bytes)
    } else {
        null
    }
}

private class PartialFailureSearchNode(
    override val name: String,
    private val partialContent: ByteArray
) : WorkspaceSearchNode {
    override val isDirectory = false
    override val isFile = true
    override fun visitChildren(visitor: (WorkspaceSearchNode) -> Boolean) = Unit
    override fun openInputStream(): InputStream = object : InputStream() {
        private var emitted = false
        override fun read(): Int = throw IOException("simulated stream failure after partial data")
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (emitted) throw IOException("simulated stream failure after partial data")
            emitted = true
            val count = minOf(length, partialContent.size)
            partialContent.copyInto(buffer, offset, 0, count)
            return count
        }
    }
}

private fun file(name: String, content: String) =
    MemorySearchNode(name, bytes = content.toByteArray(Charsets.UTF_8))

private fun testSafAdapterStopsCursorEarlyAndSearchesNestedFiles() {
    val treeUri = Uri("tree:workspace")
    val resolver = FakeSafResolver()
    resolver.directories["workspace"] = (0 until 20).map {
        FakeSafDocument("id-$it", "file-$it.txt", "text/plain", "needle".toByteArray())
    }
    val root = safDocumentNode(
        resolver, treeUri,
        FakeSafDocument("workspace", "workspace", DocumentsContract.Document.MIME_TYPE_DIR)
    )
    var visited = 0
    root.visitChildren {
        visited++
        visited < 3
    }
    check(visited == 3)
    check(resolver.lastCursor?.moveCalls == 3) { "Cursor advanced beyond the visitor's stop signal" }
    check(resolver.lastCursor?.closed == true) { "SAF cursor was not closed after early stop" }

    val nestedResolver = FakeSafResolver()
    nestedResolver.directories["root"] = listOf(
        FakeSafDocument("src", "src", DocumentsContract.Document.MIME_TYPE_DIR),
        FakeSafDocument("unknown", "unknown-entry", null),
        FakeSafDocument("readme", "README.md", "text/markdown")
    )
    nestedResolver.directories["src"] = listOf(
        FakeSafDocument("main", "Main.kt", "text/x-kotlin")
    )
    nestedResolver.fileContents["main"] = "class Main\nval token = \"needle\"".toByteArray()
    nestedResolver.fileContents["readme"] = "Nothing here".toByteArray()
    nestedResolver.fileContents["unknown"] = "needle must not be opened".toByteArray()
    val nestedRoot = safDocumentNode(
        nestedResolver, treeUri,
        FakeSafDocument("root", "workspace", DocumentsContract.Document.MIME_TYPE_DIR)
    )
    val result = WorkspaceContentSearch.search(nestedRoot, "needle")
    check(result.matches.size == 1) { "SAF adapter search did not return the nested file match: ${result.matches}" }
    check(result.matches.single().startsWith("src/Main.kt:2:"))
    check("unknown" !in nestedResolver.openedDocumentIds) {
        "A SAF row with no MIME type should not be treated as a normal file"
    }

    val fromDocument = SafWorkspaceSearchNode.fromDocument(
        nestedResolver, treeUri,
        DocumentFile(Uri("doc:root"), "workspace", null, isDirectory = true)
    )
    check(fromDocument.isDirectory && fromDocument.name == "workspace")
}

private fun testBasicRecursiveSearchAndSkips() {
    val root = MemorySearchNode("root", isDirectory = true, children = listOf(
        MemorySearchNode("src", isDirectory = true, children = listOf(
            file("Main.kt", "class Main\nval greeting = \"Hello workspace\"\n")
        )),
        MemorySearchNode(".git", isDirectory = true, children = listOf(file("config", "Hello hidden"))),
        MemorySearchNode("node_modules", isDirectory = true, children = listOf(file("dep.js", "Hello dependency"))),
        file(".secrets.txt", "Hello hidden"),
        MemorySearchNode("image.kt", bytes = byteArrayOf(0, 1, 2, 3))
    ))
    val result = WorkspaceContentSearch.search(root, "HELLO")
    check(result.matches.size == 1) { "Expected one visible text match, got ${result.matches}" }
    check(result.matches.single().startsWith("src/Main.kt:2:"))
    check(!result.truncated)
}

private fun testCaseAndExtensionFiltering() {
    val root = MemorySearchNode("root", isDirectory = true, children = listOf(
        file("One.kt", "Needle"),
        file("Two.txt", "Needle")
    ))
    val insensitive = WorkspaceContentSearch.search(root, "needle", WorkspaceSearchOptions(fileType = ".kt"))
    check(insensitive.matches.size == 1)
    val sensitive = WorkspaceContentSearch.search(
        root, "needle", WorkspaceSearchOptions(caseSensitive = true, fileType = ".kt")
    )
    check(sensitive.matches.isEmpty())
}

private fun testActualPerFileByteLimit() {
    val maxFile = 256 * 1024
    val payload = ByteArray(maxFile + 4096) { 'x'.code.toByte() }
    val needle = "MATCH_ONLY_AFTER_LIMIT".toByteArray(Charsets.UTF_8)
    needle.copyInto(payload, maxFile + 100)
    val root = MemorySearchNode("root", isDirectory = true, children = listOf(
        MemorySearchNode("oversized.txt", bytes = payload)
    ))
    val result = WorkspaceContentSearch.search(root, "MATCH_ONLY_AFTER_LIMIT")
    check(result.matches.isEmpty()) { "Search read beyond the per-file cap" }
    check(result.bytesScanned == maxFile.toLong()) { "Per-file bytes exceeded: ${result.bytesScanned}" }
    check(result.truncated) { "A file cut off at the per-file limit must be marked truncated" }
}

private fun testAggregateByteLimitUsesActualBytes() {
    val fileBytes = ByteArray(256 * 1024) { 'a'.code.toByte() }
    val children = (0 until 70).map { index ->
        MemorySearchNode("file-$index.txt", bytes = fileBytes)
    }
    val root = MemorySearchNode("root", isDirectory = true, children = children)
    val result = WorkspaceContentSearch.search(root, "not-present")
    val aggregateLimit = 16L * 1024L * 1024L
    check(result.bytesScanned == aggregateLimit) { "Aggregate budget mismatch: ${result.bytesScanned}" }
    check(result.bytesScanned <= aggregateLimit) { "Aggregate byte limit was exceeded" }
    check(result.filesScanned == 64) { "Expected exactly 64 full 256 KiB reads, got ${result.filesScanned}" }
    check(result.truncated)
}

private fun testFileCountAndDirectoryCountLimits() {
    val filesRoot = MemorySearchNode("root", isDirectory = true, children =
        (0 until 305).map { file("$it.txt", "nothing") }
    )
    val files = WorkspaceContentSearch.search(
        filesRoot, "needle", WorkspaceSearchOptions(maxFilesScanned = 12)
    )
    check(files.filesScanned == 12)
    check(files.truncated)

    val directoryRoot = MemorySearchNode("root", isDirectory = true, children = (0 until 10).map {
        MemorySearchNode("dir-$it", isDirectory = true)
    })
    val dirs = WorkspaceContentSearch.search(
        directoryRoot, "needle", WorkspaceSearchOptions(maxDirectoriesScanned = 3)
    )
    check(dirs.directoriesScanned == 3)
    check(dirs.truncated)
}

private fun testEntryAndDepthLimits() {
    val entryRoot = MemorySearchNode("root", isDirectory = true, children =
        (0 until 20).map { file("$it.txt", "nothing") }
    )
    val entryResult = WorkspaceContentSearch.search(
        entryRoot, "needle", WorkspaceSearchOptions(maxEntriesVisited = 5)
    )
    check(entryResult.entriesVisited == 5)
    check(entryResult.truncated)

    val deep = MemorySearchNode("root", isDirectory = true, children = listOf(
        MemorySearchNode("a", isDirectory = true, children = listOf(
            MemorySearchNode("b", isDirectory = true, children = listOf(
                MemorySearchNode("c", isDirectory = true, children = listOf(file("file.txt", "needle")))
            ))
        ))
    ))
    val depthResult = WorkspaceContentSearch.search(
        deep, "needle", WorkspaceSearchOptions(maxDepth = 1)
    )
    check(depthResult.matches.isEmpty())
    check(depthResult.truncated)
}

private fun testResultCapStopsWithoutReturningExtraMatches() {
    val root = MemorySearchNode("root", isDirectory = true, children =
        (0 until 5).map { file("$it.txt", "needle") }
    )
    val result = WorkspaceContentSearch.search(root, "needle", WorkspaceSearchOptions(maxResults = 2))
    check(result.matches.size == 2)
    check(result.truncated)
}

private fun testPartialStreamFailureStillConsumesBudget() {
    val partial = "needle present before provider failure".toByteArray(Charsets.UTF_8)
    val root = MemorySearchNode("root", isDirectory = true, children = listOf(
        PartialFailureSearchNode("partial.txt", partial),
        file("after.txt", "needle after partial stream")
    ))
    val result = WorkspaceContentSearch.search(root, "needle")
    check(result.bytesScanned >= partial.size.toLong()) {
        "Bytes read before provider failure were not charged to the aggregate budget"
    }
    check(result.matches.any { it.startsWith("partial.txt:1:") })
    check(result.truncated) { "Partial provider failure must be reported" }
}

private fun testUnreadableFileAndDirectoryMarkPartial() {
    val unreadableFile = MemorySearchNode("locked.txt", failOpen = true)
    val unreadableFolder = MemorySearchNode("locked-folder", isDirectory = true, failListing = true)
    val root = MemorySearchNode("root", isDirectory = true, children = listOf(
        unreadableFile, unreadableFolder
    ))
    val result = WorkspaceContentSearch.search(root, "needle")
    check(result.filesScanned == 1)
    check(result.truncated)
}

fun main() {
    val tests = listOf(
        "cursor-backed SAF adapter and lazy directory enumeration" to ::testSafAdapterStopsCursorEarlyAndSearchesNestedFiles,
        "recursive search, hidden/dependency and binary skips" to ::testBasicRecursiveSearchAndSkips,
        "case sensitivity and file-type filtering" to ::testCaseAndExtensionFiltering,
        "actual per-file byte limit" to ::testActualPerFileByteLimit,
        "actual aggregate byte limit" to ::testAggregateByteLimitUsesActualBytes,
        "file and directory traversal limits" to ::testFileCountAndDirectoryCountLimits,
        "entry and recursion-depth limits" to ::testEntryAndDepthLimits,
        "result cap stops without extra matches" to ::testResultCapStopsWithoutReturningExtraMatches,
        "partial stream failures still consume byte budget" to ::testPartialStreamFailureStillConsumesBudget,
        "unreadable files/directories report partial results" to ::testUnreadableFileAndDirectoryMarkPartial
    )
    tests.forEach { (name, test) ->
        test()
        println("PASS $name")
    }
    println("${tests.size}/${tests.size} workspace-search behavior tests passed")
}
