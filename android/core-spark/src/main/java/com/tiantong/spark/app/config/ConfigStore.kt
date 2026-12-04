package com.tiantong.spark.app.config

import android.content.Context
import com.tiantong.spark.core.ModLog
import java.io.File
import java.util.concurrent.atomic.AtomicReference

object ConfigStore {
    private const val FILE_NAME = "spark_config.json"
    private const val MISSING = -1L

    private data class Snapshot(
        val config: SparkConfig,
        val modifiedAt: Long,
        val byteSize: Long,
    )

    private val snapshot = AtomicReference<Snapshot?>(null)

    @Volatile
    private var corrupt = false

    @Volatile
    var brokenBackupPath: String? = null
        private set

    @Synchronized
    fun load(context: Context): SparkConfig {
        val file = configFile(context)
        val exists = file.exists()
        val modifiedAt = if (exists) file.lastModified() else MISSING
        val byteSize = if (exists) file.length() else MISSING

        snapshot.get()?.let { cached ->
            if (!corrupt && cached.modifiedAt == modifiedAt && cached.byteSize == byteSize) {
                return cached.config
            }
        }

        if (!exists) {
            corrupt = false
            return SparkConfig().also { snapshot.set(Snapshot(it, modifiedAt, byteSize)) }
        }

        val parsed = decodeFile(file)
        if (parsed != null) {
            corrupt = false
            brokenBackupPath = null
            snapshot.set(Snapshot(parsed, modifiedAt, byteSize))
            return parsed
        }

        corrupt = true
        quarantine(context, file)
        return snapshot.get()?.config ?: SparkConfig()
    }

    @Synchronized
    fun save(
        context: Context,
        config: SparkConfig,
    ) {
        val file = configFile(context)
        val temp = File(context.filesDir, "$FILE_NAME.tmp")
        temp.writeText(ConfigCodec.encode(config), Charsets.UTF_8)

        if (!temp.renameTo(file)) {
            runCatching {
                if (file.exists()) file.delete()
                if (temp.renameTo(file)) return@runCatching
                file.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
            }.onFailure { throw it }
            temp.delete()
        }

        corrupt = false
        snapshot.set(Snapshot(config, file.lastModified(), file.length()))
    }

    @Synchronized
    fun update(
        context: Context,
        block: (SparkConfig) -> SparkConfig,
    ): SparkConfig {
        val base = load(context)
        if (corrupt) {
            throw IllegalStateException(
                "配置文件损坏，已备份到 " + (brokenBackupPath ?: "spark_config.json.broken-*") +
                    "，为避免覆盖数据本次不保存",
            )
        }
        return block(base).also { save(context, it) }
    }

    private fun configFile(context: Context) = File(context.filesDir, FILE_NAME)

    private fun decodeFile(file: File): SparkConfig? =
        runCatching { file.readText(Charsets.UTF_8) }
            .onFailure { ModLog.w("读取配置文件失败：$it") }
            .getOrNull()
            ?.let { text ->
                runCatching { ConfigCodec.decodeOrNull(text) }
                    .onFailure { ModLog.w("解析配置内容失败：$it") }
                    .getOrNull()
            }

    private fun quarantine(context: Context, file: File) {
        if (brokenBackupPath != null) return
        runCatching {
            val backup = File(context.filesDir, "$FILE_NAME.broken-${System.currentTimeMillis()}")
            file.copyTo(backup, overwrite = true)
            brokenBackupPath = backup.absolutePath
        }
            .onFailure { ModLog.e("备份损坏配置失败：$it") }
    }
}
