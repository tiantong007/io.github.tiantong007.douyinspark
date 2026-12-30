package com.tiantong.spark.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import com.tiantong.spark.app.config.PetBonusTrigger
import com.tiantong.spark.app.config.PetRewardProgress
import com.tiantong.spark.app.config.SparkConfig
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal object PetAlarm {
    const val ACTION = "com.tiantong.spark.action.PET_REWARDS"
    private val slots = listOf(WakeKind.PET, WakeKind.PET_LAST)
    private fun enabled(cfg: SparkConfig, kind: WakeKind) = when (kind) {
        WakeKind.PET -> PetBonusTrigger.NIGHT.allowed(cfg)
        WakeKind.PET_LAST -> PetBonusTrigger.LAST.allowed(cfg)
        else -> false
    }

    private fun pending(ctx: Context, kind: WakeKind, at: Long, retry: Boolean): PendingIntent {
        val intent = Intent(ctx, AlarmReceiver::class.java).setAction(ACTION)
            .putExtra("last", kind == WakeKind.PET_LAST).putExtra("retry", retry).putExtra("due", at)
        return PendingIntent.getBroadcast(ctx, WakePolicy.jobId(kind) + (if (retry) 100 else 0), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun due(cfg: SparkConfig, kind: WakeKind, today: LocalDate): Long {
        val minute = cfg.petBonus.slot(kind == WakeKind.PET_LAST)
        return today.atTime(minute / 60, minute % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun midnight(today: LocalDate) = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun allowed(cfg: SparkConfig, kind: WakeKind, until: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (!enabled(cfg, kind) || now >= until) return false
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
        return until == midnight(today) && now >= due(cfg, kind, today)
    }

    private fun arm(ctx: Context, kind: WakeKind, at: Long, retry: Boolean = false): Boolean =
        DailyAlarm.setExact(ctx.getSystemService(AlarmManager::class.java), at, pending(ctx, kind, at, retry))

    fun active(ctx: Context, cfg: SparkConfig) =
        ctx.packageName == "io.github.tiantong007.douyinpro" && cfg.petBonus.scheduled(cfg.petDailyPlan)

    @Synchronized fun sync(ctx: Context, cfg: SparkConfig) {
        if (ctx.packageName != "io.github.tiantong007.douyinpro") return
        if (active(ctx, cfg)) ScheduleGuardService.schedule(ctx)
        else if (!DailyAlarm.isActive(cfg)) ScheduleGuardService.cancel(ctx)
        val today = LocalDate.now()
        val now = System.currentTimeMillis()
        val prefs = ctx.getSharedPreferences("pet_schedule", Context.MODE_PRIVATE)
        for (kind in slots) {
            val manager = ctx.getSystemService(AlarmManager::class.java)
            if (!enabled(cfg, kind)) {
                manager.cancel(pending(ctx, kind, 0L, false))
                manager.cancel(pending(ctx, kind, 0L, true))
                ctx.getSystemService(JobScheduler::class.java).cancel(WakePolicy.jobId(kind))
                prefs.edit().remove(kind.name).remove(kind.name + "_retry").apply()
                continue
            }
            val time = due(cfg, kind, today)
            val last = prefs.getLong(kind.name, 0L)
            if (last == time && time <= now) dispatch(ctx, cfg, kind, today)
            val at = if (time > now) time else due(cfg, kind, today.plusDays(1))
            if (arm(ctx, kind, at)) prefs.edit().putLong(kind.name, at).apply()
        }
    }

    @Synchronized fun receive(ctx: Context, cfg: SparkConfig, intent: Intent) {
        if (ctx.packageName != "io.github.tiantong007.douyinpro") return
        val kind = if (intent.getBooleanExtra("last", false)) WakeKind.PET_LAST else WakeKind.PET
        val at = intent.getLongExtra("due", 0L)
        val today = LocalDate.now()
        val retry = intent.getBooleanExtra("retry", false)
        if (!retry) {
            sync(ctx, cfg)
        } else if (PetRewardProgress.isToday(at, today.toString())) {
            dispatch(ctx, cfg, kind, today)
        }
    }

    fun needsCheck(cfg: SparkConfig, kind: WakeKind, day: String): Boolean {
        val state = runCatching { JSONObject(cfg.petStateJson) }.getOrNull() ?: return true
        if (kind == WakeKind.PET) return state.optString("nightChecked") != day
        if (state.optString("lastChecked") == day) return false
        if (state.optString("nightChecked") != day || (state.optJSONArray("pets")?.length() ?: 0) == 0) return true
        return PetRewardProgress.outstanding(cfg, state, day).isNotEmpty()
    }

    private fun dispatch(ctx: Context, cfg: SparkConfig, kind: WakeKind, today: LocalDate) {
        val until = midnight(today)
        if (!allowed(cfg, kind, until) || !needsCheck(cfg, kind, today.toString())) return
        if (kind == WakeKind.PET && enabled(cfg, WakeKind.PET_LAST) &&
            System.currentTimeMillis() >= due(cfg, WakeKind.PET_LAST, today)) return
        if (!WakeJob.enqueue(ctx, kind, until)) defer(ctx, kind, until)
    }

    fun defer(ctx: Context, kind: WakeKind, until: Long): Boolean {
        val next = System.currentTimeMillis() + 45_000L
        if (next >= until) return false
        val prefs = ctx.getSharedPreferences("pet_schedule", Context.MODE_PRIVATE)
        val key = kind.name + "_retry"
        if (prefs.getLong(key, 0L) == until || !arm(ctx, kind, next, retry = true)) return false
        prefs.edit().putLong(key, until).apply()
        return true
    }
}
