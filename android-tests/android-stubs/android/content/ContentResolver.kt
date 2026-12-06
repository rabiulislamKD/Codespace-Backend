package android.content

import android.database.Cursor
import android.net.Uri
import java.io.InputStream

open class ContentResolver {
    open fun query(
        uri: Uri,
        projection: Array<String>,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor? = null

    open fun openInputStream(uri: Uri): InputStream? = null
}
