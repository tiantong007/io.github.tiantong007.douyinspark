package com.tiantong.spark.tools.features.database.bridge

import android.database.Cursor
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Method

object DatabaseBridge {

    private const val MAX_ROWS = 200

    private val QUERY_PREFIXES = listOf("SELECT", "PRAGMA", "EXPLAIN", "WITH")

    private const val VALUE_MAX_LEN = 2000

    private const val ENCRYPTED_PREFIX = "encrypted_"

    private val connections = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private fun databasesDir(): File = File(ToolHostRuntime.requireContext().getApplicationInfo().dataDir, "databases")

    private fun safeDbFile(name: String): File? {
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return null
        return File(databasesDir(), name)
    }

    fun listDatabasesJson(): String {
        val files = databasesDir().listFiles { f -> isDbFile(f) }?.map { it.name }?.sorted() ?: emptyList()
        return JSONObject()
            .put("ok", true)
            .put("count", files.size)
            .put("databases", JSONArray(files))
            .toString()
    }

    private fun isDbFile(f: File): Boolean {
        if (!f.isFile) return false
        val name = f.name
        return !name.endsWith("-journal") && !name.endsWith("-wal") && !name.endsWith("-shm") &&
            !name.endsWith(".material")
    }

    fun listTablesJson(dbName: String): String {
        val result =
            runCatching {
                queryRows(dbName, "SELECT name, type, sql FROM sqlite_master WHERE type IN ('table','view') ORDER BY name", MAX_ROWS)
            }.getOrElse { return failedJson(it) }
        val (_, rows) = result
        return JSONObject()
            .put("ok", true)
            .put("database", dbName)
            .put("count", rows.length())
            .put("tables", rows)
            .toString()
    }

    fun queryJson(
        dbName: String,
        sql: String,
        maxRows: Int,
    ): String {
        val trimmed = sql.trim()
        if (trimmed.isEmpty()) return failedJson(IllegalArgumentException("SQL 为空"))
        if (QUERY_PREFIXES.none { trimmed.startsWith(it, ignoreCase = true) }) {
            return failedJson(IllegalArgumentException("查询只允许 SELECT / PRAGMA / EXPLAIN / WITH；写操作用 execute-database-statement"))
        }
        val limit = maxRows.coerceIn(1, MAX_ROWS)

        val (columns, rows) =
            runCatching {
                queryRows(dbName, trimmed, limit)
            }.getOrElse {
                evict(dbName)
                return failedJson(it)
            }

        val sb = StringBuilder()
        if (rows.length() == 0) {
            sb.append("0 rows.")
        } else {
            sb.append(rows.length()).append(" row(s):")
            for (i in 0 until rows.length()) {
                sb.append('\n')
                val row = rows.optJSONObject(i) ?: continue
                sb.append(columns.joinToString(", ") { c -> "$c=${formatValue(row.opt(c))}" })
            }
        }
        return JSONObject().put("ok", true).put("output", sb.toString()).toString()
    }

    fun executeJson(
        dbName: String,
        sql: String,
    ): String {
        val trimmed = sql.trim()
        if (trimmed.isEmpty()) return failedJson(IllegalArgumentException("SQL 为空"))

        runCatching {
            val db = connectionOf(dbName)
            if (dbName.startsWith(ENCRYPTED_PREFIX)) {
                WcdbMethod.execSQL(db, trimmed)
            } else {
                (db as android.database.sqlite.SQLiteDatabase).execSQL(trimmed)
            }
        }.getOrElse {
            evict(dbName)
            return failedJson(it)
        }

        return JSONObject().put("ok", true).put("output", "Statement executed.").toString()
    }

    private fun queryRows(
        dbName: String,
        sql: String,
        limit: Int,
    ): Pair<Array<String>, JSONArray> {
        val db = connectionOf(dbName)
        return if (dbName.startsWith(ENCRYPTED_PREFIX)) {
            val cursor = WcdbMethod.rawQuery(db, sql)
            try {
                cursorToRows(cursor, limit)
            } finally {
                runCatching { cursor.close() }
            }
        } else {
            (db as android.database.sqlite.SQLiteDatabase)
                .rawQuery(sql, null)
                .use { cursorToRows(it, limit) }
        }
    }

    private fun connectionOf(dbName: String): Any {
        val file = safeDbFile(dbName) ?: throw IllegalArgumentException("非法的数据库名: $dbName")
        connections[dbName]?.let { cached ->
            if (file.isFile) return cached
            evict(dbName)
        }
        if (!file.isFile) throw IllegalArgumentException("数据库不存在: $dbName")
        val db = if (dbName.startsWith(ENCRYPTED_PREFIX)) openEncrypted(file) else openPlain(file)
        connections[dbName] = db
        return db
    }

    private fun evict(dbName: String) {
        val stale = connections.remove(dbName) ?: return
        runCatching {
            if (dbName.startsWith(ENCRYPTED_PREFIX)) {
                WcdbMethod.close(stale)
            } else {
                (stale as android.database.sqlite.SQLiteDatabase).close()
            }
        }
    }

    private fun openPlain(file: File): Any =
        android.database.sqlite.SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READWRITE,
        )

    private fun openEncrypted(file: File): Any {
        val cl = ToolHostRuntime.requireClassLoader()
        val dbClass = Class.forName("com.tencent.wcdb.compat.SQLiteDatabase", false, cl)
        val open =
            WcdbMethod.locateOpen(dbClass)
                ?: throw IllegalStateException("WCDB 打开方法未定位")
        return open.invoke(null, file.absolutePath, passwordFor(file.name), WcdbMethod.cipherSpec(cl), null)
            ?: throw IllegalStateException("WCDB 打开失败")
    }

    private fun passwordFor(dbName: String): ByteArray {
        val uid =
            Regex("\\d{16,}").findAll(dbName).maxByOrNull { it.value.length }?.value
                ?: throw IllegalArgumentException("文件名中无账号 uid: $dbName")
        return "byte${uid}imwcdb${uid}dance".toByteArray()
    }

    private object WcdbMethod {
        @Volatile
        private var openMethod: Method? = null

        @Volatile
        private var specTemplate: Any? = null

        @Volatile
        private var resolved = false

        private fun resolve(dbClass: Class<*>) {
            if (resolved) return
            synchronized(this) {
                if (resolved) return
                runCatching {
                    val cl = dbClass.classLoader
                    val specClass = Class.forName("com.tencent.wcdb.compat.SQLiteCipherSpec", false, cl)
                    val errorType =
                        Class.forName(
                            "com.tencent.wcdb.compat.DatabaseErrorHandler",
                            false,
                            cl,
                        )

                    openMethod =
                        dbClass.declaredMethods.firstOrNull { m ->
                            java.lang.reflect.Modifier
                                .isStatic(m.modifiers) &&
                                m.parameterCount == 4 &&
                                m.parameterTypes[0] == String::class.java &&
                                m.parameterTypes[1] == ByteArray::class.java &&
                                m.parameterTypes[2] == specClass &&
                                m.parameterTypes[3] == errorType
                        }

                    val spec = specClass.getDeclaredConstructor().newInstance()
                    val versionSetter =
                        specClass.declaredMethods.singleOrNull { m ->
                            m.parameterCount == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType
                        } ?: run {
                            ToolModLog.w("WCDB：加密参数版本设置方法未定位")
                            return@runCatching
                        }
                    versionSetter.invoke(spec, 3)
                    specTemplate = spec
                }.onFailure { ToolModLog.w("WCDB 方法定位失败: $it") }
                resolved = true
            }
        }

        fun locateOpen(dbClass: Class<*>): Method? {
            resolve(dbClass)
            return openMethod
        }

        fun cipherSpec(cl: ClassLoader): Any? {
            resolve(Class.forName("com.tencent.wcdb.compat.SQLiteDatabase", false, cl))
            return specTemplate
        }

        fun rawQuery(
            db: Any,
            sql: String,
        ): Cursor =
            db.javaClass.methods
                .first { it.name == "rawQuery" && it.parameterCount == 2 }
                .invoke(db, sql, arrayOfNulls<Any?>(0)) as Cursor

        fun execSQL(
            db: Any,
            sql: String,
        ) {
            db.javaClass.methods
                .first { it.name == "execSQL" && it.parameterCount == 2 }
                .invoke(db, sql, null)
        }

        fun close(db: Any) {
            db.javaClass.methods
                .first { it.name == "close" && it.parameterCount == 0 }
                .invoke(db)
        }
    }

    private fun cursorToRows(
        cursor: Cursor,
        limit: Int,
    ): Pair<Array<String>, JSONArray> {
        val columns = Array(cursor.columnCount) { cursor.getColumnName(it) }
        val rows = JSONArray()
        while (cursor.moveToNext() && rows.length() < limit) {
            val row = JSONObject()
            for (i in columns.indices) {
                row.put(columns[i], cursorValue(cursor, i))
            }
            rows.put(row)
        }
        return columns to rows
    }

    private fun cursorValue(
        cursor: Cursor,
        index: Int,
    ): Any =
        when (cursor.getType(index)) {
            Cursor.FIELD_TYPE_NULL -> ""
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
            Cursor.FIELD_TYPE_BLOB -> "blob(${cursor.getBlob(index).size} bytes)"
            else -> cursor.getString(index) ?: ""
        }

    private fun formatValue(value: Any?): String {
        if (value == null || value == JSONObject.NULL) return ""
        val text = value.toString().replace('\n', ' ').replace('\r', ' ')
        return if (text.length > VALUE_MAX_LEN) text.take(VALUE_MAX_LEN) + "…(${text.length})" else text
    }

    private fun failedJson(error: Throwable): String {
        val cause = (error.cause ?: error)
        val message = cause.message ?: cause.toString()
        val code = Regex("Code: (\\d+)").find(message)?.groupValues?.getOrNull(1) ?: "1"
        return JSONObject()
            .put("ok", false)
            .put(
                "error",
                "Statement failed: ${cause.javaClass.simpleName} (code $code, errno 0): $message",
            ).toString()
    }
}
