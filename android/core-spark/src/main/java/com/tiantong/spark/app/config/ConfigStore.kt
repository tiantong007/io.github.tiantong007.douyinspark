package com.tiantong.spark.app.config

import android.content.Context
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.model.ConversationSnapshot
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

    private fun status(context: Context) = context.getSharedPreferences("spark_host_status", Context.MODE_PRIVATE)

    @Synchronized
    fun note(context: Context, text: String, at: Long) {
        status(context).edit().putString("note", text).putLong("noteAt", at).apply()
    }

    @Synchronized
    fun touchHost(context: Context, at: Long) {
        val prefs = status(context)
        if (at > prefs.getLong("alive", 0L)) prefs.edit().putLong("alive", at).apply()
    }

    private fun loadWithStatus(context: Context): SparkConfig {
        val cfg = loadUnlocked(context)
        val prefs = status(context)
        val at = prefs.getLong("noteAt", 0L)
        val alive = prefs.getLong("alive", 0L)
        val newer = at > cfg.hostNoteAt
        if (!newer && alive <= cfg.hostAliveAt) return cfg
        return cfg.copy(
            hostNote = if (newer) prefs.getString("note", "").orEmpty() else cfg.hostNote,
            hostNoteAt = if (newer) at else cfg.hostNoteAt,
            hostAliveAt = maxOf(alive, cfg.hostAliveAt),
        )
    }

    @Synchronized
    fun load(context: Context): SparkConfig =
        withFileLock(context) {
            loadWithStatus(context)
        }

    @Synchronized
    fun save(context: Context, config: SparkConfig) {
        update(context) { current ->
            check(config.roster.owner == current.roster.owner)
            config.copy(
                snapshots = current.snapshots, roster = current.roster, petRuns = current.petRuns,
                petDailyPlan = current.petDailyPlan, petBonus = current.petBonus,
                petDailyDate = current.petDailyDate, petDailyResult = current.petDailyResult,
                petLastResult = current.petLastResult, petStateJson = current.petStateJson,
            )
        }
    }

    @Synchronized
    fun update(context: Context, block: (SparkConfig) -> SparkConfig): SparkConfig =
        withFileLock(context) {
            val base = loadWithStatus(context)
            if (corrupt) {
                throw IllegalStateException(
                    "配置文件损坏，已备份到 " + (brokenBackupPath ?: "spark_config.json.broken-*") +
                        "，为避免覆盖数据本次不保存",
                )
            }
            block(base).also { next ->
                if (next !== base) {
                    saveUnlocked(context, next)
                    if (base.roster.owner.isNotBlank() && base.roster.owner != next.roster.owner) {
                        status(context).edit().remove("note").remove("noteAt").commit()
                    }
                }
            }
        }

    fun activateRoster(context: Context, owner: String): Boolean {
        var changed = false
        update(context) { current ->
            require(owner.isNotBlank() && owner != "0")
            val previous = current.roster.owner
            changed = previous != owner
            when {
                previous == owner -> current
                previous.isBlank() -> current.copy(roster = current.roster.copy(owner = owner))
                else -> {
                    val file = accountFile(context, owner)
                    val saved = if (file.exists()) checkNotNull(readFile(file)) else SparkConfig()
                    check(saved.roster.owner == owner || !file.exists())
                    writeAtomic(accountFile(context, previous), SparkConfig().withRoster(current, previous))
                    current.withRoster(saved, owner)
                }
            }
        }
        return changed
    }

    fun recordRoster(
        context: Context,
        owner: String,
        rows: List<ConversationSnapshot>,
        total: Int,
        stable: Boolean,
    ): SparkConfig = update(context) { current ->
        check(owner == current.roster.owner)
        val now = System.currentTimeMillis()
        val merged = current.mergeSnapshots(rows, now, total, stable)
        if (merged.roster.complete) merged.pruneTemplates(now) else merged
    }

    private fun accountFile(context: Context, owner: String): File {
        val key = java.util.UUID.nameUUIDFromBytes(owner.toByteArray())
        return File(context.filesDir, "spark_roster_$key.json")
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
        writeAtomic(configFile(context), config)
        corrupt = false
        brokenBackupPath = null
        cache.set(config)
    }

    private fun writeAtomic(file: File, config: SparkConfig) {
        val temp = File(file.parentFile, file.name + ".tmp")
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
