package com.tiantong.spark.app.alarm

import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.SparkConfig

object WakeLog {
    private const val MAX = 200
    private const val SEP = "|"

    data class Entry(val at: Long, val method: DailyAlarm.LaunchMethod, val detail: String = "")

    fun record(
        context: Context,
        method: DailyAlarm.LaunchMethod,
        detail: String = "",
    ) {
        runCatching {
            ConfigStore.update(context) { c ->
                val clean = detail.replace("|", "/").replace("\n", " ").take(300)
                val line = System.currentTimeMillis().toString() + SEP + method.name +
                    if (clean.isBlank()) "" else SEP + clean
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
            Entry(at, method, parts.getOrNull(2).orEmpty())
        }
}
