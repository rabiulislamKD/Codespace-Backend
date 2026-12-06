package androidx.documentfile.provider

import android.net.Uri
import android.provider.DocumentsContract

class DocumentFile(
    val uri: Uri,
    val name: String?,
    val type: String?,
    val isDirectory: Boolean = type == DocumentsContract.Document.MIME_TYPE_DIR
)
