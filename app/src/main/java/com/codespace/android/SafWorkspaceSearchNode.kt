package com.codespace.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.InputStream

/**
 * Cursor-backed SAF node. Unlike DocumentFile.listFiles(), child enumeration
 * stays lazy, so entry limits can stop a large provider directory early.
 */
internal class SafWorkspaceSearchNode(
    private val contentResolver: ContentResolver,
    private val treeUri: Uri,
    private val documentId: String,
    override val name: String,
    private val mimeType: String?
) : WorkspaceSearchNode {
    override val isDirectory: Boolean
        get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR

    override val isFile: Boolean
        get() = !isDirectory && !mimeType.isNullOrEmpty()

    override fun visitChildren(visitor: (WorkspaceSearchNode) -> Boolean) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val cursor = contentResolver.query(childrenUri, projection, null, null, null)
            ?: throw IllegalStateException("SAF provider returned no directory cursor for $name")
        cursor.use { rows ->
            val idIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val typeIndex = rows.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            require(idIndex >= 0 && nameIndex >= 0 && typeIndex >= 0) {
                "SAF provider omitted required directory columns for $name"
            }
            while (rows.moveToNext()) {
                val childId = rows.getString(idIndex)
                    ?: throw IllegalStateException("SAF provider returned a child without a document ID")
                val childName = rows.getString(nameIndex).orEmpty()
                val childType = rows.getString(typeIndex)
                val child = SafWorkspaceSearchNode(
                    contentResolver = contentResolver,
                    treeUri = treeUri,
                    documentId = childId,
                    name = childName,
                    mimeType = childType
                )
                if (!visitor(child)) break
            }
        }
    }

    override fun openInputStream(): InputStream? {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return contentResolver.openInputStream(documentUri)
    }

    companion object {
        fun fromDocument(
            contentResolver: ContentResolver,
            treeUri: Uri,
            document: androidx.documentfile.provider.DocumentFile
        ): SafWorkspaceSearchNode {
            val documentId = DocumentsContract.getDocumentId(document.uri)
            return SafWorkspaceSearchNode(
                contentResolver = contentResolver,
                treeUri = treeUri,
                documentId = documentId,
                name = document.name.orEmpty(),
                // DocumentFile.type is null for directories; restore the raw
                // DocumentsContract directory MIME type for the search node.
                mimeType = if (document.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else document.type
            )
        }
    }
}
