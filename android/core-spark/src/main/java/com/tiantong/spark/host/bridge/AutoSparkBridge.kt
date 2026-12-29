package com.tiantong.spark.host.bridge

import com.tiantong.spark.app.config.SparkConfig
import android.content.Context
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.BuiltinTemplates
import com.tiantong.spark.app.config.ConfigClient
import org.json.JSONObject
import java.util.Calendar
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

val DEFAULT_SCRIPT: String get() = BuiltinTemplates.GREETING.body

private val watcherHandler = android.os.Handler(android.os.Looper.getMainLooper())

private val visibleActivities = java.util.concurrent.atomic.AtomicInteger(0)

private val watcherInstalled = java.util.concurrent.atomic.AtomicBoolean(false)

private val lastHostTouchMs = java.util.concurrent.atomic.AtomicLong(0L)

@Volatile
internal var lastAutoRunMs = 0L

internal fun touchHostIfStale(context: Context) {
    val now = System.currentTimeMillis()
    val last = lastHostTouchMs.get()
    if (now - last in 0L until HOST_TOUCH_INTERVAL_MS || !lastHostTouchMs.compareAndSet(last, now)) return
    if (!ConfigClient.touchHost(context, now)) lastHostTouchMs.compareAndSet(now, 0L)
}

private var watcherContext: Context? = null

private fun lastRunFile(context: Context) = java.io.File(context.filesDir, "spark_last_auto_day")

internal fun lastRunDay(context: Context): String =
    runCatching { lastRunFile(context).readText().trim() }.getOrDefault("")

internal fun markRunDay(
    context: Context,
    day: String,
): Boolean {
    val saved = ConfigClient.markRunDay(context, day)
    if (saved) runCatching { lastRunFile(context).writeText(day) }
    return saved
}

internal fun shouldCheckNow(config: SparkConfig): Boolean {
    if (!config.checkAtAlarmOnly) return true
    if (config.alarmHour !in 0..23) return true
    val target =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, config.alarmHour)
            set(Calendar.MINUTE, config.alarmMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    val diff = System.currentTimeMillis() - target
    val windowAfterMs = config.checkWindowMinutes.coerceIn(1, 24 * 60).toLong() * 60_000L
    return diff >= -ALARM_WINDOW_BEFORE_MS && diff <= windowAfterMs
}

fun startDayWatcher(application: android.app.Application) {
    if (!watcherInstalled.compareAndSet(false, true)) return
    val context = application.applicationContext ?: application
    watcherContext = context
    application.registerActivityLifecycleCallbacks(
        object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit

            override fun onActivityPaused(activity: android.app.Activity) = Unit

            override fun onActivityStarted(activity: android.app.Activity) {
                val enteredForeground = visibleActivities.getAndIncrement() == 0

                Thread {
                    touchHostIfStale(context)
                    when {
                        enteredForeground -> runOnActivityWorker(context, AutoTrigger.FOREGROUND)
                        lastRunDay(context) != dayKey() -> runOnActivityWorker(context, AutoTrigger.DAY)
                        else -> pushSnapshotIfStale(context)
                    }
                }.start()
                rescheduleWatcher()
            }

            override fun onActivityStopped(activity: android.app.Activity) {
                if (visibleActivities.decrementAndGet() <= 0) {
                    visibleActivities.set(0)
                    watcherHandler.removeCallbacksAndMessages(null)
                }
            }

            override fun onActivitySaveInstanceState(
                activity: android.app.Activity,
                outState: android.os.Bundle,
            ) = Unit

            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        },
    )
}

@Volatile
internal var lastSnapshotFailMs = 0L

private fun rescheduleWatcher() {
    val context = watcherContext ?: return
    watcherHandler.removeCallbacksAndMessages(null)
    if (visibleActivities.get() <= 0) return
    watcherHandler.postDelayed(
        {
            requestAutoRound(context, AutoTrigger.DAY)
            rescheduleWatcher()
        },
        watcherDelayMs(),
    )
}

private fun watcherDelayMs(): Long {
    val calendar = java.util.Calendar.getInstance()
    val minutes = calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 + calendar.get(java.util.Calendar.MINUTE)
    val lateWindow = 23 * 60 + 58
    val eveningStart = 23 * 60 + 30
    val earlyWindow = 5
    val failedRecently = System.currentTimeMillis() - lastSnapshotFailMs < 5 * 60_000L
    return when {

        minutes >= lateWindow || minutes < earlyWindow -> if (failedRecently) 60_000L else 5_000L

        minutes >= eveningStart -> 60_000L

        else -> ((eveningStart - minutes).toLong() * 60_000L).coerceAtLeast(60_000L)
    }
}

internal fun error(message: String): JSONObject = JSONObject().put("ok", false).put("error", message)

data class RefreshOutcome(
    val ok: Boolean,
    val detail: String,
    val partial: Boolean = false,
    val review: Int = 0,
) {
    internal var fetched: Fetched? = null
}
