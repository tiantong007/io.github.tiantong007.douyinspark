package com.tiantong.spark.app.alarm

import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
