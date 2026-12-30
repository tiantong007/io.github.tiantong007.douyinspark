package com.tiantong.spark.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.core.ModLog

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread({
            try {
                dispatch(app, intent)
            } catch (e: Exception) {
                ModLog.e("唤醒安排失败", e)
            } finally {
                pending.finish()
            }
        }, "spark-alarm").start()
    }

    private fun dispatch(app: Context, intent: Intent) {
        if (intent.action == DailyAlarm.ACTION_TEST) {
            val until = intent.getLongExtra("until", 0L)
            if (System.currentTimeMillis() >= until || !WakeJob.enqueue(app, WakeKind.TEST, until)) {
                WakeLog.record(app, method = DailyAlarm.LaunchMethod.FAILED, trigger = "手动测试",
                    outcome = "测试未执行，系统调度超时或任务已在排队")
            }
            return
        }
        val config = ConfigStore.load(app)
        if (intent.action == PetAlarm.ACTION) {
            PetAlarm.receive(app, config, intent)
            return
        }
        if (intent.action !in setOf(DailyAlarm.ACTION_ALARM, DailyAlarm.ACTION_RETRY, DailyAlarm.ACTION_RECOVER)) {
            PetAlarm.sync(app, config)
        }
        if (!DailyAlarm.isActive(config)) {
            DailyAlarm.sync(app, config)
            return
        }
        if (DailyAlarm.yieldsToFull(app)) {
            DailyAlarm.arm(app, config.alarmHour, config.alarmMinute)
            return
        }
        val now = System.currentTimeMillis()
        val kind = when (intent.action) {
            DailyAlarm.ACTION_ALARM -> {
                DailyAlarm.arm(app, config.alarmHour, config.alarmMinute)
                WakeKind.DAILY
            }
            DailyAlarm.ACTION_RETRY -> WakeKind.RETRY
            DailyAlarm.ACTION_RECOVER -> if (intent.getBooleanExtra("retry", false)) WakeKind.RETRY else WakeKind.CATCH_UP
            else -> {
                DailyAlarm.arm(app, config.alarmHour, config.alarmMinute)
                ScheduleGuardService.schedule(app)
                return
            }
        }
        if (kind == WakeKind.RETRY && !config.retryEnabled) return
        val until = intent.getLongExtra("until", now + WakeSchedule.window(config))
        if (now >= until) return
        if (WakeJob.enqueue(app, kind, until)) {
            if (kind == WakeKind.DAILY) WakeSchedule.handled(app, now)
        } else {
            DailyAlarm.defer(app, kind == WakeKind.RETRY, until)
            WakeLog.record(app, method = DailyAlarm.LaunchMethod.FAILED, trigger = "闹钟", detail = "系统未接收任务")
        }
    }
}
