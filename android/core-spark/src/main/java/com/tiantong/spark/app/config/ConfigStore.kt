package com.tiantong.spark.app.config

import android.content.Context
import com.tiantong.spark.core.ModLog
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference

object ConfigStore {
    private const val FILE_NAME = "spark_config.json"
    private const val LOCK_NAME = "$FILE_NAME.lock"

    private val cache = AtomicReference<SparkConfig?>(null)

    @Volatile
    private var corrupt = false

    @Volatile
    var brokenBackupPath: String? = null
        private set

    @Synchronized
    fun load(context: Context): SparkConfig =
        withFileLock(context) {
            loadUnlocked(context)
        }

    @Synchronized
    fun save(context: Context, config: SparkConfig) {
        withFileLock(context) {
            saveUnlocked(context, config)
        }
    }

    @Synchronized
    fun update(context: Context, block: (SparkConfig) -> SparkConfig): SparkConfig =
        withFileLock(context) {
            val base = loadUnlocked(context)
            if (corrupt) {
                throw IllegalStateException(
                    "配置文件损坏，已备份到 " + (brokenBackupPath ?: "spark_config.json.broken-*") +
                        "，为避免覆盖数据本次不保存",
                )
            }
            block(base).also { saveUnlocked(context, it) }
        }

    private fun loadUnlocked(context: Context): SparkConfig {
        val file = configFile(context)
        if (!file.exists()) {
            corrupt = false
            brokenBackupPath = null
            return SparkConfig().also { cache.set(it) }
        }

        val parsed = readFile(file)
        if (parsed != null) {
            corrupt = false
            brokenBackupPath = null
            cache.set(parsed)
            return parsed
        }

        corrupt = true
        backUpBroken(context, file)
        return cache.get() ?: SparkConfig()
    }

    private fun saveUnlocked(context: Context, config: SparkConfig) {
        val file = configFile(context)
        val temp = File(context.filesDir, "$FILE_NAME.tmp")
        try {
            FileOutputStream(temp).use { output ->
                output.write(ConfigCodec.encode(config).toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (temp.exists()) temp.delete()
        }

        corrupt = false
        brokenBackupPath = null
        cache.set(config)
    }

    private inline fun <T> withFileLock(context: Context, block: () -> T): T {
        val lock = File(context.filesDir, LOCK_NAME)
        return FileOutputStream(lock, true).use { output ->
            val fileLock = output.channel.lock()
            try {
                block()
            } finally {
                fileLock.release()
            }
        }
    }

    private fun configFile(context: Context) = File(context.filesDir, FILE_NAME)

    private fun readFile(file: File): SparkConfig? =
        runCatching { file.readText(Charsets.UTF_8) }
            .onFailure { ModLog.w("读取配置文件失败：$it") }
            .getOrNull()
            ?.let { text ->
                runCatching { ConfigCodec.decodeOrNull(text) }
                    .onFailure { ModLog.w("解析配置内容失败：$it") }
                    .getOrNull()
            }

    private fun backUpBroken(context: Context, file: File) {
        if (brokenBackupPath != null) return
        runCatching {
            val backup = File(context.filesDir, "$FILE_NAME.broken-${System.currentTimeMillis()}")
            file.copyTo(backup, overwrite = true)
            brokenBackupPath = backup.absolutePath
        }.onFailure { ModLog.e("备份损坏配置失败：$it") }
    }
}
