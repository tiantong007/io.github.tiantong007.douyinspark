package com.tiantong.spark.app.alarm

import java.util.Calendar

internal object RunScheduler {

    data class RetryPlan(
        val nextRound: Int,
        val at: Long,
        val clearPending: Boolean,
    )

    fun planRetry(
        enabled: Boolean,
        maxRounds: Int,
        retryDay: String,
        today: String,
        retryRound: Int,
        startHour: Int,
        startMinute: Int,
        intervalMin: Int,
        now: Long,
    ): RetryPlan {
        if (!enabled || maxRounds <= 0) return RetryPlan(0, -1L, clearPending = true)
        val round = if (retryDay == today) retryRound else 0
        if (round >= maxRounds) return RetryPlan(round, -1L, clearPending = true)
        val nextRound = round + 1
        val at = nextAt(startHour, startMinute, intervalMin, nextRound, now)
        if (at <= 0L) return RetryPlan(round, -1L, clearPending = true)
        return RetryPlan(nextRound, at, clearPending = false)
    }

    fun nextAt(
        startHour: Int,
        startMinute: Int,
        intervalMin: Int,
        round: Int,
        now: Long,
    ): Long {
        val step = intervalMin.coerceAtLeast(1).toLong() * 60_000L
        val at: Long =
            if (startHour in 0..23) {
                val c =
                    Calendar.getInstance().apply {
                        timeInMillis = now
                        set(Calendar.HOUR_OF_DAY, startHour)
                        set(Calendar.MINUTE, startMinute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                var t = c.timeInMillis + (round - 1) * step
                if (t < now) {
                    val k = (now - t) / step + 1
                    t += k * step
                }
                t
            } else {
                now + step
            }
        val dayOfAt = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.DAY_OF_YEAR)
        val dayOfNow = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.DAY_OF_YEAR)
        return if (dayOfAt != dayOfNow) -1L else at
    }
}
