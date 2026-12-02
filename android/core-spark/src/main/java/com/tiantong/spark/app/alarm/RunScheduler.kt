package com.tiantong.spark.app.alarm

import java.util.Calendar

/**
 * 纯函数排程器：不读配置、不写存储、不排闹钟，只根据「今天跑了几轮」算出下一步。
 *
 * 把它从 [RetryPlanner] 里拆出来，是为了能在 JVM 单测里直接验证轮数/跨天行为，
 * 不用拉起 Android 的 ConfigStore / AlarmManager。
 */
internal object RunScheduler {
    /** 一轮补发的计划：下一轮序号、触发时刻（0/-1 表示不再排）、是否清掉 pending。 */
    data class RetryPlan(
        val nextRound: Int,
        val at: Long,
        val clearPending: Boolean,
    )

    /**
     * @param retryDay 配置里记录的补发日期（yyyy-MM-dd）
     * @param today 今天（yyyy-MM-dd）
     * @param retryRound 配置里记录的已跑轮数
     * @param now 当前时间戳（毫秒），测试可注入
     */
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

    /** 计算第 [round] 轮补发的时刻；跨越到明天或间隔非法返回 -1。 */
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
