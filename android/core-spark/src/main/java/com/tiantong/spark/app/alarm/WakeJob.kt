package com.tiantong.spark.app.alarm

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import com.tiantong.spark.core.ModLog

class WakeJob : JobService() {
    private val workers = java.util.concurrent.ConcurrentHashMap<Int, Thread>()

    override fun onStartJob(params: JobParameters): Boolean {
        val kind = WakeKind.valueOf(params.extras.getString("kind") ?: return false)
        val until = params.extras.getLong("until")
        val worker = Thread({
            try {
                if (System.currentTimeMillis() < until) {
                    val result = WakeRunner(applicationContext, kind, until).execute()
                    if (result == "已有唤醒任务运行") {
                        if (kind == WakeKind.TEST) {
                            WakeLog.record(applicationContext, method = DailyAlarm.LaunchMethod.FAILED,
                                trigger = "手动测试", outcome = result)
                        } else if (kind.pet) PetAlarm.defer(applicationContext, kind, until)
                        else DailyAlarm.defer(applicationContext, kind == WakeKind.RETRY, until)
                    }
                } else {
                    WakeLog.record(applicationContext, method = DailyAlarm.LaunchMethod.FAILED,
                        trigger = if (kind == WakeKind.TEST) "手动测试" else "闹钟",
                        outcome = "系统调度延迟，已错过检查时段")
                }
            } catch (e: Exception) {
                ModLog.e("定时唤醒执行中断", e)
            } finally {
                if (workers.remove(params.jobId, Thread.currentThread())) jobFinished(params, false)
            }
        }, "spark-wake")
        if (workers.putIfAbsent(params.jobId, worker) != null) return false
        worker.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        workers.remove(params.jobId)?.interrupt()
        return false
    }

    companion object {
        internal fun enqueue(ctx: Context, kind: WakeKind, until: Long): Boolean {
            val scheduler = ctx.getSystemService(JobScheduler::class.java)
            val id = WakePolicy.jobId(kind)
            if (scheduler.getPendingJob(id) != null) return kind != WakeKind.TEST
            val extras = PersistableBundle().apply {
                putString("kind", kind.name)
                putLong("until", until)
            }
            val job = JobInfo.Builder(id, ComponentName(ctx, WakeJob::class.java))
                .setExtras(extras).setOverrideDeadline(0L).build()
            return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        }

        internal fun cancel(ctx: Context, all: Boolean) {
            val scheduler = ctx.getSystemService(JobScheduler::class.java)
            if (all) scheduler.cancel(WakePolicy.jobId(WakeKind.DAILY))
            scheduler.cancel(WakePolicy.jobId(WakeKind.RETRY))
        }
    }
}
