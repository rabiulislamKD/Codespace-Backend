package com.codespace.android

import android.database.sqlite.SQLiteDatabase
import android.database.Cursor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** App-private SQLite workspace databases; no arbitrary filesystem or network database access. */
internal object AndroidLocalDatabase {
    private const val MAX_DATABASE_BYTES = 128L * 1024L * 1024L
    private const val MAX_ROWS = 1000
    private val validName = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    private val open = java.util.concurrent.ConcurrentHashMap<String, SQLiteDatabase>()

    private fun root(workspace: File): File = File(workspace, ".codespace-data").canonicalFile.also { it.mkdirs(); require(it.path.startsWith(workspace.canonicalPath + File.separator)) }
    private fun dbFile(workspace: File, name: String, maxBytes: Long = MAX_DATABASE_BYTES, enforceSize: Boolean = true): File {
        require(validName.matches(name)) { "Database name must use letters, numbers, dot, dash or underscore" }
        require(maxBytes in 1L..MAX_DATABASE_BYTES) { "Invalid database size limit" }
        val base = root(workspace); val f = File(base, if (name.endsWith(".db", ignoreCase = true)) name else "$name.db").canonicalFile
        require(f.parentFile == base) { "Database path escapes local data directory" }
        require(!enforceSize || !f.exists() || f.length() <= maxBytes) { "Database exceeds ${maxBytes / (1024 * 1024)} MB limit" }
        return f
    }
    private fun key(file: File) = file.absolutePath
    private fun closeHandle(db: SQLiteDatabase) {
        if (!db.isOpen) return
        runCatching { db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { } }
        db.close()
    }
    fun list(workspace: File): JSONObject {
        val rows = JSONArray()
        root(workspace).listFiles()?.filter { it.isFile && it.extension.equals("db", true) }?.sortedBy { it.name }?.forEach { rows.put(JSONObject().put("name", it.name).put("size", it.length()).put("lastModified", it.lastModified())) }
        return JSONObject().put("databases", rows).put("directory", root(workspace).absolutePath)
    }
    @Synchronized fun open(workspace: File, name: String, create: Boolean, maxBytes: Long = MAX_DATABASE_BYTES): JSONObject {
        val f = dbFile(workspace, name, maxBytes)
        require(create || f.isFile) { "Database does not exist; set create=true to create it" }
        require(!File(f.absolutePath + "-wal").let { it.exists() && it.length() > 0L } &&
            !File(f.absolutePath + "-shm").let { it.exists() && it.length() > 0L }) {
            "Database has an external SQLite WAL/SHM sidecar; close it in its previous owner before opening in CodeSpace"
        }
        open[key(f)]?.let { old ->
            closeHandle(old)
            open.remove(key(f), old)
        }
        val db = SQLiteDatabase.openDatabase(f.absolutePath, null, SQLiteDatabase.OPEN_READWRITE or if (create) SQLiteDatabase.CREATE_IF_NECESSARY else 0)
        db.setMaximumSize(maxBytes)
        open.put(key(f), db)
        return JSONObject().put("opened", true).put("name", f.name).put("path", f.absolutePath).put("size", f.length())
    }
    @Synchronized fun hasOpen(workspace: File): Boolean {
        val base = File(workspace, ".codespace-data").canonicalFile
        return open.keys.any { it.startsWith(base.path + File.separator) }
    }
    @Synchronized fun close(workspace: File, name: String, maxBytes: Long = MAX_DATABASE_BYTES): JSONObject {
        // Closing must remain possible even if a write grew the file beyond its export limit.
        // sync-out will then fail safely on the mirror's per-file bound after the handle is closed.
        val f = dbFile(workspace, name, maxBytes, enforceSize = false)
        open[key(f)]?.let { db ->
            closeHandle(db)
            open.remove(key(f), db)
        }
        val sidecars = listOf("-wal", "-shm", "-journal").map { File(f.absolutePath + it) }.filter { it.exists() && it.length() > 0L }
        require(sidecars.isEmpty()) { "SQLite sidecar files remain after close; SAF sync was withheld to avoid exporting an inconsistent database" }
        return JSONObject().put("closed", true).put("name", f.name)
    }
    @Synchronized fun query(workspace: File, name: String, sqlRaw: String, maxBytes: Long = MAX_DATABASE_BYTES): JSONObject {
        val f = dbFile(workspace, name, maxBytes); val db = open[key(f)] ?: throw IllegalStateException("Open the database before querying it")
        require(db.isOpen) { "Database is closed" }
        val sql = sqlRaw.trim().removeSuffix(";").trim()
        require(sql.isNotEmpty() && sql.length <= 64_000 && !sql.contains('\u0000')) { "SQL must be 1–64 KB" }
        require(!sql.contains(';')) { "Only one SQL statement is allowed" }
        val upper = sql.replace(Regex("^/\\*.*?\\*/\\s*", RegexOption.DOT_MATCHES_ALL), "").trimStart().uppercase()
        val safeWith = upper.startsWith("WITH") && Regex("\\bSELECT\\b").containsMatchIn(upper) && !Regex("\\b(INSERT|UPDATE|DELETE|REPLACE)\\b").containsMatchIn(upper)
        val readOnly = upper.startsWith("SELECT") || safeWith || upper.startsWith("EXPLAIN") || Regex("^PRAGMA\\s+(table_info|table_xinfo|table_list|index_list|index_info|foreign_key_list|database_list|compile_options|foreign_key_check)\\b", RegexOption.IGNORE_CASE).containsMatchIn(upper)
        require(readOnly || Regex("^(INSERT|UPDATE|DELETE|CREATE|ALTER|DROP|REPLACE)\\b", RegexOption.IGNORE_CASE).containsMatchIn(upper)) { "Unsupported SQL statement" }
        if (readOnly) {
            val cursor = db.rawQuery(sql, null)
            return cursor.use { cursorToJson(it, MAX_ROWS) }.put("readOnly", true).put("database", f.name)
        }
        db.beginTransaction()
        return try {
            db.execSQL(sql)
            val changed = db.compileStatement("SELECT changes()").simpleQueryForLong().toInt()
            db.setTransactionSuccessful()
            JSONObject().put("ok", true).put("rowsAffected", changed).put("lastInsertRowId", db.compileStatement("SELECT last_insert_rowid()").simpleQueryForLong()).put("readOnly", false).put("database", f.name)
        } finally { db.endTransaction() }
    }
    private fun cursorToJson(c: Cursor, maxRows: Int): JSONObject {
        val columns = JSONArray(); c.columnNames.forEach { columns.put(it) }
        val rows = JSONArray(); var count = 0
        while (c.moveToNext() && count < maxRows) {
            val row = JSONArray()
            c.columnNames.forEachIndexed { i, _ ->
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> row.put(JSONObject.NULL)
                    Cursor.FIELD_TYPE_INTEGER -> row.put(c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> row.put(c.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> row.put("[BLOB ${c.getBlob(i)?.size ?: 0} bytes]")
                    else -> row.put(c.getString(i)?.take(20_000))
                }
            }
            rows.put(row); count++
        }
        return JSONObject().put("columns", columns).put("rows", rows).put("rowCount", count).put("truncated", !c.isAfterLast)
    }
    @Synchronized fun schema(workspace: File, name: String, maxBytes: Long = MAX_DATABASE_BYTES): JSONObject {
        val f = dbFile(workspace, name, maxBytes); val db = open[key(f)] ?: throw IllegalStateException("Open the database before reading its schema")
        val cursor = db.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE type IN ('table','view','index','trigger') ORDER BY type,name", null)
        return cursor.use { cursorToJson(it, 1000) }.put("database", f.name)
    }
    @Synchronized fun closeAll() {
        open.entries.toList().forEach { entry ->
            runCatching { closeHandle(entry.value); open.remove(entry.key, entry.value) }
        }
    }
}
