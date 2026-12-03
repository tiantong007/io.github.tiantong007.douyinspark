package com.tiantong.spark.app.config

import android.content.Context
import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.app.config.SparkConfig
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import com.tiantong.spark.app.provider.ConfigProvider

object ConfigStore {
    private const val FILE_NAME = "spark_config.json"

    private class Cached(
        val config: SparkConfig,
        val stamp: Long,
        val size: Long,
    )

    private val cache = AtomicReference<Cached?>(null)

    @Volatile
    private var broken = false

    @Volatile
    var brokenBackupPath: String? = null
        private set

    @Synchronized
    fun load(context: Context): SparkConfig {
        val file = File(context.filesDir, FILE_NAME)
        val stamp = if (file.exists()) file.lastModified() else NO_FILE
        val size = if (file.exists()) file.length() else NO_FILE
        val cached = cache.get()

        if (cached != null && cached.stamp == stamp && cached.size == size && !broken) return cached.config

        if (!file.exists()) {
            broken = false
            val fresh = SparkConfig()
            cache.set(Cached(fresh, stamp, size))
            return fresh
        }

        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        val decoded = text?.let { runCatching { ConfigCodec.decodeOrNull(it) }.getOrNull() }
        if (decoded != null) {
            broken = false
            brokenBackupPath = null
            cache.set(Cached(decoded, stamp, size))
            return decoded
        }

        broken = true
        if (brokenBackupPath == null) {
            runCatching {
                val backup = File(context.filesDir, "$FILE_NAME.broken-${System.currentTimeMillis()}")
                file.copyTo(backup, overwrite = true)
                brokenBackupPath = backup.absolutePath
            }
        }
        cached?.let { return it.config }
        return SparkConfig()
    }

    @Synchronized
    fun save(
        context: Context,
        config: SparkConfig,
    ) {
        val file = File(context.filesDir, FILE_NAME)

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
        broken = false
        cache.set(Cached(config, file.lastModified(), file.length()))
    }

    @Synchronized
    fun update(
        context: Context,
        block: (SparkConfig) -> SparkConfig,
    ): SparkConfig {
        val base = load(context)
        if (broken) {
            throw IllegalStateException(
                "配置文件损坏，已备份到 " + (brokenBackupPath ?: "spark_config.json.broken-*") +
                    "，为避免覆盖数据本次不保存",
            )
        }
        val next = block(base)
        save(context, next)
        return next
    }

    private const val NO_FILE = -1L
}
