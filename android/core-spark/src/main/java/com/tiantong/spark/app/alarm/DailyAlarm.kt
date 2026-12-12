package com.tiantong.spark.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.core.ModLog
import java.util.Calendar

object DailyAlarm {
    private const val REQUEST_CODE = 0x5A17
    private const val RETRY_REQUEST_CODE = 0x5A19

    const val ACTION_ALARM = "com.tiantong.spark.action.DAILY_ALARM"
    const val ACTION_RETRY = "com.tiantong.spark.action.RETRY_ALARM"

    private const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"

    private const val PRELOAD_ATTEMPTS = 3
    private const val PRELOAD_INTERVAL_MS = 10_000L
    private const val PRELOAD_BUDGET_MS = 45_000L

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

    fun arm(context: Context, hour: Int, minute: Int) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = pendingIntent(context) ?: return
        runCatching { manager.cancel(pending) }.onFailure { ModLog.w("取消闹钟失败：$it") }
        if (hour !in 0..23) return
        val at = nextTriggerAt(hour, minute)
        if (at <= 0L) return
        setExact(manager, at, pending)
    }

    fun schedule(context: Context, hour: Int, minute: Int) {
        if (hour !in 0..23 || nextTriggerAt(hour, minute) <= 0L) {
            cancel(context)
            ScheduleGuardService.cancel(context)
            return
        }
        arm(context, hour, minute)
        ScheduleGuardService.schedule(context)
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

    fun cancelRetry(context: Context) {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = retryPendingIntent(context) ?: return
        runCatching { manager.cancel(pending) }.onFailure { ModLog.w("取消闹钟失败：$it") }
    }

    private fun setExact(manager: AlarmManager, at: Long, pending: PendingIntent) {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
        runCatching {
            if (exact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }.onFailure { e ->
            ModLog.w("setExact 失败，退回 setAndAllowWhileIdle：$e")
            runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
                .onFailure { ModLog.e("setAndAllowWhileIdle 也失败，闹钟未注册：$it") }
        }
    }

    fun canScheduleExact(context: Context): Boolean {
        val manager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
    }

    @Volatile
    var lastLaunchError: String? = null
    var lastLaunchPath: String = ""
        private set

    @Volatile
    private var lastPreloadError: String? = null

    fun launchDouyin(context: Context): LaunchMethod {
        lastLaunchError = null
        lastLaunchPath = ""
        val mode =
            runCatching { ConfigStore.load(context).launchMode }
                .onFailure { ModLog.w("读取 launchMode 失败，按 auto 处理：$it") }
                .getOrDefault("auto")
        val rootAllowed = mode != "preload"
        val preloadAllowed = mode != "root"
        if (rootAllowed) {
            if (RootShell.hasRoot()) {
                if (tryPreload(context)) {
                    lastLaunchPath = "root·provider 静默预载（不拉界面）"
                    return LaunchMethod.PRELOAD
                }
                val wasForeground = RootShell.foregroundPackage() == DOUYIN_PACKAGE
                if (!wasForeground) {
                    runCatching { stopDouyin() }.onFailure { ModLog.w("冷启动前停止抖音失败：$it") }
                }
                RootShell.monkeyLaunch(DOUYIN_PACKAGE)?.let {
                    lastLaunchPath = "root·monkey 冷启动（拉界面" + (if (wasForeground) "，未杀进程" else "，先杀旧进程") + "）"
                    return it
                }
                lastLaunchError = "root 启动失败（抖音未安装或被系统拦截）"
            } else {
                lastLaunchError = "root 未授权"
            }
            if (!preloadAllowed) {
                lastLaunchPath = "root 通道失败，未回退"
                return LaunchMethod.FAILED
            }
            lastLaunchError += "，回退免 root"
        }
        if (preloadAllowed && tryPreload(context)) {
            lastLaunchPath = "免root·provider 预载（不拉界面）"
            return LaunchMethod.PRELOAD
        }
        lastLaunchPath = "全部通道失败"
        lastLaunchError = listOfNotNull(
            lastLaunchError ?: if (mode == "preload") "仅免 root" else null,
            lastPreloadError,
        ).joinToString("；")
        return LaunchMethod.FAILED
    }

    private fun tryPreload(context: Context): Boolean {
        var attempt = 0
        val deadline = System.currentTimeMillis() + PRELOAD_BUDGET_MS
        while (true) {
            attempt++
            if (probePreload(context)) {
                if (attempt > 1) ModLog.i("provider 预载第 $attempt 次成功")
                return true
            }
            val retryAt = System.currentTimeMillis() + PRELOAD_INTERVAL_MS
            if (attempt >= PRELOAD_ATTEMPTS || retryAt >= deadline) break
            ModLog.w("provider 预载第 $attempt 次失败（$lastPreloadError），${PRELOAD_INTERVAL_MS / 1000} 秒后重试")
            runCatching { Thread.sleep(PRELOAD_INTERVAL_MS) }
        }
        lastPreloadError = "provider 预载 $attempt 次均失败：${lastPreloadError ?: "未知"}"
        return false
    }

    private fun probePreload(context: Context): Boolean =
        try {
            val uri = Uri.parse("content://$DOUYIN_PACKAGE.depths.pre.load")
            val client = context.contentResolver.acquireUnstableContentProviderClient(uri)
            if (client != null) {
                runCatching { client.close() }
                true
            } else {
                lastPreloadError = "provider 返回 null（抖音自启动被关闭或未安装）"
                false
            }
        } catch (error: Throwable) {
            lastPreloadError = error.javaClass.simpleName + ": " + (error.message ?: "无 message")
            false
        }

    fun stopDouyin(): Boolean = RootShell.amKill(DOUYIN_PACKAGE)

    fun coldLaunch(): LaunchMethod {
        lastLaunchPath = ""
        if (!RootShell.hasRoot()) {
            lastLaunchPath = "升级失败：root 未授权"
            return LaunchMethod.FAILED
        }
        val wasForeground = RootShell.foregroundPackage() == DOUYIN_PACKAGE
        if (!wasForeground) {
            runCatching { stopDouyin() }.onFailure { ModLog.w("升级冷启动前停止抖音失败：$it") }
        }
        val method = RootShell.monkeyLaunch(DOUYIN_PACKAGE)
        lastLaunchPath = if (method == null) {
            "升级冷启动失败"
        } else {
            "root·monkey 冷启动（拉界面" + (if (wasForeground) "，未杀进程" else "，先杀旧进程") + "）"
        }
        return method ?: LaunchMethod.FAILED
    }

    enum class LaunchMethod {
        PRELOAD,
        MONKEY,
        FAILED,
    }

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
