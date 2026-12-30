package com.tiantong.spark.app.alarm

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.tiantong.spark.app.config.ConfigStore

class ScheduleGuardService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        runCatching {
            val config = ConfigStore.load(applicationContext)
            if (DailyAlarm.isActive(config)) WakeSchedule.guard(applicationContext, config)
            if (PetAlarm.active(applicationContext, config)) PetAlarm.sync(applicationContext, config)
            else if (!DailyAlarm.isActive(config)) cancel(applicationContext)
        }.onFailure { Log.w(TAG, "调度兜底重排闹钟失败", it) }

        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        private const val TAG = "SparkJobGuard"

        private const val PERIOD_MS = 15 * 60 * 1000L

        internal const val JOB_ID = 0x5A18

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val info =
                JobInfo
                    .Builder(JOB_ID, ComponentName(context, ScheduleGuardService::class.java))
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .build()
            runCatching { check(scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS) }
                .onFailure { Log.w(TAG, "登记兜底 Job 失败", it) }
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            runCatching { scheduler.cancel(JOB_ID) }
        }
    }
}
