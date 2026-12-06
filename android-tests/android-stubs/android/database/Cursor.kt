package android.database

interface Cursor : java.io.Closeable {
    fun getColumnIndex(columnName: String): Int
    fun moveToNext(): Boolean
    fun getString(columnIndex: Int): String?
}
