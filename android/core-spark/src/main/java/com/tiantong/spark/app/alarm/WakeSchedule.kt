package com.tiantong.spark.app.alarm

import android.content.Context
import com.tiantong.spark.app.config.SparkConfig

internal object WakeSchedule {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("wake_schedule", Context.MODE_PRIVATE)

    fun update(ctx: Context, cfg: SparkConfig, active: Boolean): Boolean {
        val p = prefs(ctx)
        val key = if (active) cfg.alarmHour * 60 + cfg.alarmMinute else -1
        if (p.getInt("slot", -2) == key) return false
        p.edit().putInt("slot", key).putLong("expected", 0L).putLong("handled", 0L).apply()
        return true
    }

    fun armed(ctx: Context, at: Long, success: Boolean) {
        prefs(ctx).edit().putLong("expected", if (success) at else 0L).apply()
    }

    fun current(ctx: Context) = prefs(ctx).getLong("expected", 0L) > System.currentTimeMillis()
    fun handled(ctx: Context, at: Long) = prefs(ctx).edit().putLong("handled", at).apply()
    fun window(cfg: SparkConfig) = cfg.checkWindowMinutes.coerceIn(1, 720) * 60_000L

    @Synchronized fun guard(ctx: Context, cfg: SparkConfig) {
        val now = System.currentTimeMillis()
        val p = prefs(ctx)
        val due = p.getLong("expected", 0L)
        val previous = p.getLong("handled", 0L)
        p.edit().putLong("checked", now).apply()
        if (due > now && due - now < 120_000L) return
        if (due in (now - 90_000L)..now) return
        if (cfg.inSendWindow() && WakePolicy.canCatchUp(due, now, window(cfg), previous, cfg.lastAutoRunAt)) {
            if (!WakeJob.enqueue(ctx, WakeKind.CATCH_UP, due + window(cfg))) return
            handled(ctx, now)
        }
        DailyAlarm.arm(ctx, cfg.alarmHour, cfg.alarmMinute)
    }

    fun diagnostic(ctx: Context): String {
        val p = prefs(ctx)
        val checked = p.getLong("checked", 0L)
        val next = p.getLong("expected", 0L)
        fun date(at: Long) = android.text.format.DateFormat.format("MM-dd HH:mm", at)
        val registration = when {
            p.getInt("slot", -1) < 0 -> "未开启"
            next > 0 -> "已提交，计划 ${date(next)}"
            else -> "未确认"
        }
        val scheduled = ctx.getSystemService(android.app.job.JobScheduler::class.java)
            .getPendingJob(ScheduleGuardService.JOB_ID) != null
        return "每日闹钟：$registration\n定时维护：" + (if (scheduled) "已登记" else "未登记") +
            "\n最近检查：" + (if (checked > 0) date(checked) else "暂无记录")
    }
}
