package android.provider

import android.net.Uri

object DocumentsContract {
    object Document {
        const val COLUMN_DOCUMENT_ID = "document_id"
        const val COLUMN_DISPLAY_NAME = "display_name"
        const val COLUMN_MIME_TYPE = "mime_type"
        const val MIME_TYPE_DIR = "vnd.android.document/directory"
    }

    fun buildChildDocumentsUriUsingTree(treeUri: Uri, parentDocumentId: String) =
        Uri("children:${treeUri.value}:$parentDocumentId")

    fun buildDocumentUriUsingTree(treeUri: Uri, documentId: String) = Uri("doc:${treeUri.value}:$documentId")

    fun getDocumentId(documentUri: Uri): String = documentUri.value.substringAfterLast(":")
}
