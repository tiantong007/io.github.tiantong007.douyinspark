package com.tiantong.spark.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.core.ModLog
import java.util.Calendar

object DailyAlarm {
    private const val REQUEST_CODE = 0x5A17
    private const val RETRY_REQUEST_CODE = 0x5A19

    const val ACTION_ALARM = "com.tiantong.spark.action.DAILY_ALARM"
    const val ACTION_RETRY = "com.tiantong.spark.action.RETRY_ALARM"

    const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    const val ACTION_RECOVER = "com.tiantong.spark.action.RECOVER_ALARM"
    internal const val ACTION_TEST = "com.tiantong.spark.action.TEST_ALARM"

    internal fun scheduleTest(context: Context): Boolean {
        val at = System.currentTimeMillis() + 15_000L
        val intent = Intent(context, AlarmReceiver::class.java).setAction(ACTION_TEST)
            .putExtra("until", at + 60_000L)
        val pending = PendingIntent.getBroadcast(context, 0x5A23, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return setExact(context.getSystemService(AlarmManager::class.java), at, pending)
    }

    internal fun preload(context: Context): Boolean = try {
        val uri = Uri.parse("content://$DOUYIN_PACKAGE.depths.pre.load")
        context.contentResolver.acquireUnstableContentProviderClient(uri)?.use { true } ?: false
    } catch (e: Exception) {
        ModLog.w("预载失败：${e.javaClass.simpleName}")
        false
    }

    internal fun yieldsToFull(context: Context) = context.packageName == "io.github.tiantong007.douyinspark" &&
        runCatching { context.packageManager.getApplicationInfo("io.github.tiantong007.douyinpro", 0) }.isSuccess

    internal fun isActive(config: SparkConfig) = WakePolicy.active(config.enabled, config.alarmHour)

    internal fun sync(context: Context, config: SparkConfig) {
        PetAlarm.sync(context, config)
        val active = isActive(config)
        val changed = WakeSchedule.update(context, config, active)
        if (!active || !config.retryEnabled || changed) {
            cancelRetry(context)
            WakeJob.cancel(context, !active || changed)
        }
        if (!active || changed) cancelRecovery(context)
        if (!active) {
            cancel(context)
            if (!PetAlarm.active(context, config)) ScheduleGuardService.cancel(context)
            return
        }
        if (changed) arm(context, config.alarmHour, config.alarmMinute)
        else if (!WakeSchedule.current(context)) WakeSchedule.guard(context, config)
        ScheduleGuardService.schedule(context)
    }

    private fun cancelRetry(context: Context) {
        retryPendingIntent(context)?.let { context.getSystemService(AlarmManager::class.java).cancel(it) }
    }

    internal fun cancelRecovery(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(recovery(context, false, 0L))
    }

    internal fun defer(context: Context, retry: Boolean, until: Long): Boolean {
        val at = System.currentTimeMillis() + WakePolicy.RETRY_DELAY
        if (at >= until) return false
        return setExact(context.getSystemService(AlarmManager::class.java), at, recovery(context, retry, until))
    }

    private fun recovery(context: Context, retry: Boolean, until: Long) = PendingIntent.getBroadcast(
        context, 0x5A20, Intent(context, AlarmReceiver::class.java).setAction(ACTION_RECOVER)
            .putExtra("retry", retry).putExtra("until", until),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun nextTriggerAt(hour: Int, minute: Int, now: Long = System.currentTimeMillis()): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = now
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        if (calendar.timeInMillis <= now) calendar.add(Calendar.DAY_OF_YEAR, 1)
        return calendar.timeInMillis
    }

    internal fun arm(context: Context, hour: Int, minute: Int) {
        if (hour !in 0..23) return
        val at = nextTriggerAt(hour, minute)
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending = pendingIntent(context) ?: return
        WakeSchedule.armed(context, at, setExact(manager, at, pending))
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pendingIntent(context) ?: return
        runCatching { manager.cancel(pending) }.onFailure { ModLog.w("取消闹钟失败：$it") }
    }

    fun scheduleRetryAt(context: Context, at: Long) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = retryPendingIntent(context) ?: return
        runCatching { manager.cancel(pending) }.onFailure { ModLog.w("取消闹钟失败：$it") }
        if (at <= System.currentTimeMillis()) return
        setExact(manager, at, pending)
    }

    internal fun setExact(manager: AlarmManager, at: Long, pending: PendingIntent): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }.recoverCatching {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }.onFailure { ModLog.e("闹钟未注册：$it") }.isSuccess
    }

    enum class LaunchMethod { ONLINE, PRELOAD, LAUNCHER, MONKEY, FAILED }

    private fun pendingIntent(context: Context): PendingIntent? =
        runCatching {
            PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                Intent(context, AlarmReceiver::class.java).setAction(ACTION_ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.onFailure { ModLog.e("创建闹钟 PendingIntent 失败：$it") }
            .getOrNull()

    private fun retryPendingIntent(context: Context): PendingIntent? =
        runCatching {
            PendingIntent.getBroadcast(
                context,
                RETRY_REQUEST_CODE,
                Intent(context, AlarmReceiver::class.java).setAction(ACTION_RETRY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }.onFailure { ModLog.e("创建重试 PendingIntent 失败：$it") }
            .getOrNull()
}
