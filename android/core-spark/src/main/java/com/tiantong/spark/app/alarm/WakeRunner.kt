package com.tiantong.spark.app.alarm

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.core.ModLog

internal class WakeRunner(
    private val app: Context,
    private val kind: WakeKind,
    private val until: Long = 0L,
) {
    private val test = kind == WakeKind.TEST
    private val retry = kind == WakeKind.RETRY
    private val started = System.currentTimeMillis()
    private val initial = device()
    @Volatile private var takeover = !initial.locked
    private var launched = false
    private var coldUsed = false
    private var muted = false
    private var method = DailyAlarm.LaunchMethod.ONLINE
    private val steps = mutableListOf(initial.label)
    private lateinit var run: WakeSession
    private lateinit var config: SparkConfig

    private val userPresent = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            takeover = true
        }
    }

    private fun observeUnlock() {
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(userPresent, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(userPresent, filter)
    }

    private fun device() = DeviceState(
        app.getSystemService(KeyguardManager::class.java).isKeyguardLocked,
        app.getSystemService(PowerManager::class.java).isInteractive,
    )

    private fun stillLocked(): Boolean {
        val state = device()
        if (!state.locked || (!initial.interactive && state.interactive)) takeover = true
        return state.locked && !takeover
    }

    private fun allowed(c: SparkConfig) = if (kind.pet) {
        PetAlarm.allowed(c, kind, until)
    } else test || (DailyAlarm.isActive(c) && (!retry || c.retryEnabled))
    private fun active(): Boolean {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
        val c = ConfigStore.load(app)
        if (kind.pet) return allowed(c) && c.launchMode == config.launchMode && c.roster.owner == config.roster.owner &&
            c.petDailyPlan == config.petDailyPlan && c.petBonus == config.petBonus
        return allowed(c) && c.launchMode == config.launchMode &&
            c.alarmHour == config.alarmHour && c.alarmMinute == config.alarmMinute
    }

    fun execute(): String {
        config = ConfigStore.load(app)
        if (!allowed(config)) return "已取消"
        if (kind.pet && !PetAlarm.needsCheck(config, kind, java.time.LocalDate.now().toString())) return "已核对"
        if (DailyAlarm.yieldsToFull(app)) {
            val text = "双版同装，请在 Full 版使用唤醒"
            WakeLog.record(app, started, DailyAlarm.LaunchMethod.FAILED, "已跳过", outcome = text)
            return text
        }
        run = WakeSession.begin(kind) ?: return "已有唤醒任务运行"
        var result = "已中断"
        try {
            observeUnlock()
            if (retry) ConfigStore.update(app) { it.copy(retryPending = true) }
            result = drive()
        } catch (e: InterruptedException) {
            result = "已中断，停止后续操作"
        } catch (e: Exception) {
            ModLog.e("唤醒失败", e)
            result = "失败：${e.javaClass.simpleName}"
        } finally {
            try {
                runCatching { app.unregisterReceiver(userPresent) }
                if (muted) VolumeGuard.restore(app)
                if (launched && WakePolicy.mayClose(true, takeover, stillLocked(), config.afterRunAction, run.complete) &&
                    active() && RootShell.foregroundPackage() == DailyAlarm.DOUYIN_PACKAGE && stillLocked()) {
                    steps += if (RootShell.amKill(DailyAlarm.DOUYIN_PACKAGE)) "已关闭本次启动" else "关闭未确认"
                }
                if (takeover && initial.locked) steps += "用户接管，不切换应用"
                if (retry) ConfigStore.update(app) { it.copy(retryPending = false) }
                if (!test && !kind.pet && run.phase in setOf(WakePhase.DONE, WakePhase.PARTIAL) && active()) {
                    DailyAlarm.cancelRecovery(app)
                    RetryPlanner.afterRun(app)
                }
            } catch (e: Exception) {
                ModLog.w("唤醒收尾异常：$e")
            } finally {
                WakeSession.close(run)
                val trigger = when (kind) {
                    WakeKind.DAILY -> "定时闹钟"
                    WakeKind.RETRY -> "补发闹钟"
                    WakeKind.CATCH_UP -> "延后执行"
                    WakeKind.TEST -> "手动测试"
                    WakeKind.PET -> "精灵定时补领"
                    WakeKind.PET_LAST -> "精灵最后补查"
                }
                val seconds = (System.currentTimeMillis() - started).coerceAtLeast(0) / 1000
                val logged = if (run.phase == WakePhase.WAITING) DailyAlarm.LaunchMethod.FAILED else method
                WakeLog.record(app, started, logged, trigger, steps.joinToString(" → "), run.message,
                    result + " · " + seconds + "秒", run.phase.name)
            }
        }
        return result + run.message.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()
    }

    private fun drive(): String {
        val mode = config.launchMode
        if (!test && !kind.pet && !config.inSendWindow()) return "已跳过：当前不在发送时段"
        if (mode == "root" && !test && !RootShell.hasRoot()) return "失败：未获 Root 授权"
        val budget = (config.snapshots.size.toLong() * (20L + config.renewRules.sendGapMaxSec) + 120L)
            .coerceIn(240L, 900L) * 1000L
        val deadline = SystemClock.elapsedRealtime() + budget
        var attempts = 0
        var nextTry = SystemClock.elapsedRealtime() + 2_000L
        var nextSignal = 0L
        steps += "探测模块"
        while (SystemClock.elapsedRealtime() < deadline) {
            if (kind.pet && System.currentTimeMillis() >= until) return "补领时段已结束"
            val now = SystemClock.elapsedRealtime()
            val locked = stillLocked()
            if (!locked && muted) {
                VolumeGuard.restore(app)
                muted = false
            }
            val restart = WakePolicy.canRestart(mode, kind, locked, takeover, coldUsed)
            val phase = run.phase
            val action = WakePolicy.decide(phase, now - run.changed, restart)
            val enhanced = mode == "enhanced" && restart && phase == WakePhase.WAITING && now >= nextTry
            when {
                action == WakeAction.FINISH -> return when (phase) {
                    WakePhase.DONE -> if (test) "测试通过" else "完成"
                    WakePhase.PARTIAL -> "部分失败"
                    WakePhase.SKIPPED -> if (!test && run.message.contains("运行") && active() &&
                        postpone()) "正在执行其他任务，已延后" else "已跳过"
                    else -> "执行失败"
                }
                action == WakeAction.DEFER -> return defer()
                action == WakeAction.RESTART || enhanced -> {
                    if (!active()) return "已取消"
                    if (!RootShell.hasRoot()) return if (enhanced) "失败：未获 Root 授权" else defer()
                    if (!stillLocked()) continue
                    if (run.phase != phase) continue
                    run = WakeSession.restart(run, phase) ?: continue
                    coldUsed = true
                    if (!stillLocked() || !active()) return defer()
                    steps += "锁屏恢复"
                    if (config.muteDuringRun) {
                        VolumeGuard.mute(app)
                        muted = true
                    }
                    if (!stillLocked() || !active()) return defer()
                    val stopped = RootShell.amKill(DailyAlarm.DOUYIN_PACKAGE)
                    if (!stopped) return "失败：旧进程停止未确认"
                    if (!stillLocked() || !active()) return defer()
                    method = DailyAlarm.LaunchMethod.LAUNCHER
                    launched = RootShell.launchPackage(DailyAlarm.DOUYIN_PACKAGE)
                    steps += if (launched) "已重新启动" else "启动待确认"
                    nextSignal = 0L
                }
                phase == WakePhase.WAITING && !coldUsed && attempts < 3 && now >= nextTry -> {
                    if (!active()) return "已取消"
                    method = DailyAlarm.LaunchMethod.PRELOAD
                    val ready = DailyAlarm.preload(app)
                    steps += if (ready) "静默预载" else "预载未响应"
                    attempts = if (ready) 3 else attempts + 1
                    nextTry = now + attempts * 3_000L
                    nextSignal = 0L
                }
                phase == WakePhase.WAITING && now >= nextSignal -> {
                    app.sendBroadcast(Intent(ConfigContract.ACTION_AUTO_RUN).setPackage(DailyAlarm.DOUYIN_PACKAGE)
                        .putExtra(ConfigContract.EXTRA_AUTO_START, run.id))
                    nextSignal = now + 2_000L
                }
            }
            Thread.sleep(if (phase == WakePhase.WAITING) 250L else 800L)
        }
        return "超时，执行状态待确认，未强停"
    }

    private fun postpone() = if (kind.pet) PetAlarm.defer(app, kind, until) else DailyAlarm.defer(app, retry, until)

    private fun defer(): String {
        val reason = if (run.phase == WakePhase.WAITING) "模块无响应" else "消息服务未就绪"
        if (!test && active() && postpone()) return "$reason，已安排重试"
        return "失败：$reason"
    }
}
