package com.tiantong.spark.app.alarm

import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 待燃补发的排程器。主发送 / 每一轮补发跑完后调用 [afterRun]：
 * 如果开了补发且当天还有轮数，就在 `start + round * interval` 处安排下一次补发闹钟。
 *
 * 具体「下一轮几点」的算法在 [RunScheduler]，这里只负责读写配置和排闹钟。
 */
internal object RetryPlanner {
    private fun dayStr(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun afterRun(context: Context) {
        runCatching {
            val config = ConfigStore.load(context)
            val today = dayStr()
            val plan =
                RunScheduler.planRetry(
                    enabled = config.retryEnabled,
                    maxRounds = config.retryMaxRounds,
                    retryDay = config.retryDay,
                    today = today,
                    retryRound = config.retryRound,
                    startHour = config.retryStartHour,
                    startMinute = config.retryStartMinute,
                    intervalMin = config.retryIntervalMin,
                    now = System.currentTimeMillis(),
                )
            if (plan.clearPending) {
                ConfigStore.update(context) { it.copy(retryDay = today, retryRound = plan.nextRound, retryPending = false) }
                return
            }
            ConfigStore.update(context) { it.copy(retryDay = today, retryRound = plan.nextRound) }
            DailyAlarm.scheduleRetryAt(context, plan.at)
        }
    }
}
