package com.tiantong.spark.app.alarm

import com.tiantong.spark.core.TimeFmt
import android.content.Context
import com.tiantong.spark.app.config.ConfigStore

internal object RetryPlanner {
    private fun dayStr(): String = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)

    fun afterRun(context: Context) {
        runCatching {
            val config = ConfigStore.load(context)
            val today = dayStr()
            val plan =
                RunScheduler.planRetry(
                    enabled = DailyAlarm.isActive(config) && config.retryEnabled,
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
            ConfigStore.update(context) { it.copy(retryDay = today, retryRound = plan.nextRound, retryPending = false) }
            DailyAlarm.scheduleRetryAt(context, plan.at)
        }
    }
}
