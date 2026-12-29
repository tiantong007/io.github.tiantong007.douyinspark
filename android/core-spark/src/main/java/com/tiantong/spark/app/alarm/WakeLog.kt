package com.tiantong.spark.app.alarm

import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.SparkConfig

object WakeLog {
    private const val MAX = 200
    private const val SEP = "|"
    private const val FIELDS = 7

    data class Entry(
        val at: Long,
        val method: DailyAlarm.LaunchMethod,
        val trigger: String = "",
        val path: String = "",
        val detail: String = "",
        val outcome: String = "",
        val note: String = "",
    )

    fun record(
        context: Context,
        at: Long = System.currentTimeMillis(),
        method: DailyAlarm.LaunchMethod,
        trigger: String,
        path: String = "",
        detail: String = "",
        outcome: String = "",
        note: String = "",
    ) {
        runCatching {
            ConfigStore.update(context) { c ->
                val line = at.toString() + SEP + method.name + SEP + clean(trigger) + SEP +
                    clean(path) + SEP + clean(detail) + SEP + clean(outcome) + SEP + clean(note)
                val lines = (c.wakeLog.split('\n').filter { it.isNotBlank() } + line).takeLast(MAX)
                c.copy(wakeLog = lines.joinToString("\n"))
            }
        }
    }

    fun entries(config: SparkConfig): List<Entry> =
        config.wakeLog.split('\n').filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split(SEP)
            val at = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val name = parts.getOrNull(1) ?: return@mapNotNull null
            val method = DailyAlarm.LaunchMethod.values().firstOrNull { it.name == name } ?: return@mapNotNull null
            if (parts.size >= FIELDS) {
                Entry(at, method, parts[2], parts[3], parts[4], parts[5], parts[6])
            } else if (parts.size >= 6) {
                Entry(at, method, parts[2], parts[3], parts[4], parts[5])
            } else {
                Entry(at, method, "", "", parts.getOrNull(2).orEmpty(), "")
            }
        }

    private fun clean(raw: String): String = raw.replace(SEP, "/").replace("\n", " ").take(120)
}
