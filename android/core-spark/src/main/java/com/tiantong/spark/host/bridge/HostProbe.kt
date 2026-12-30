package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.app.alarm.WakePhase
import com.tiantong.spark.app.alarm.WakeKind
import android.content.Intent
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.provider.ConfigContract
import java.util.Date
import com.tiantong.spark.core.DouToastHelper

internal fun wakeModule(context: Context) {
    touchHostIfStale(context)
    runCatching {
        context.sendBroadcast(
            Intent(ConfigContract.ACTION_WAKE)
                .setPackage(ModuleIdentity.packageName)
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
        )
    }.onFailure { ModLog.e("唤醒模块进程失败", it) }
    Thread.sleep(WAKE_WAIT_MS)
    if (ConfigClient.read(context) != null) return

    if (!isModuleStopped(context)) {
        ModLog.w("模块配置不可读：模块 App 仍在运行，只是这一轮没读到")
        return
    }
    ModLog.w("模块 App 处于停用状态，配置不可读")
    val today = dayKey(Date())

    if (lastRunDay(context) == today) return
    hintModuleStoppedOncePerDay(context, today)
}

internal fun isModuleStopped(context: Context): Boolean =
    runCatching {
        val flags = context.packageManager.getApplicationInfo(ModuleIdentity.packageName, 0).flags
        (flags and android.content.pm.ApplicationInfo.FLAG_STOPPED) != 0
    }.getOrDefault(false)

private fun stoppedHintDayFile(context: Context) = java.io.File(context.filesDir, "spark_module_stopped_hint_day")

internal fun hintModuleStoppedOncePerDay(
    context: Context,
    today: String,
) {
    val file = stoppedHintDayFile(context)
    if (runCatching { file.readText().trim() }.getOrDefault("") == today) return
    runCatching { file.writeText(today) }
    com.tiantong.spark.core.DouToastHelper.show(
        context,
        "（${ModuleIdentity.displayName(context)}：模块 App 被系统停用，请打开一次）",
    )
}

fun scheduleOnAppStart() {
    HostRuntime.context?.let { requestAutoRound(it, AutoTrigger.START) }
}

internal enum class AutoTrigger { START, FOREGROUND, DAY, ALARM }

internal class AutoRoundGate {
    private val active = java.util.concurrent.atomic.AtomicBoolean(false)
    fun claim(): Boolean = active.compareAndSet(false, true)
    fun release() { active.set(false) }
}

private val autoRounds = AutoRoundGate()
private var lastForegroundScanMs = 0L

internal fun requestAutoRound(context: Context, trigger: AutoTrigger, alarmStart: Long = 0L) {
    if (!autoRounds.claim()) {
        val blockedBySend = alarmStart > 0L && renewRunning.get()
        if (blockedBySend) Thread {
            ConfigClient.wakePhase(context, alarmStart, WakePhase.SKIPPED, "已有任务运行，稍后再试")
        }.start()
        return
    }
    try {
        Thread({
            performClaimedRound(context, trigger, alarmStart)
        }, "spark-auto-run").apply { isDaemon = true }.start()
    } catch (t: Throwable) {
        autoRounds.release()
        throw t
    }
}

internal fun runOnActivityWorker(context: Context, trigger: AutoTrigger) {
    if (autoRounds.claim()) performClaimedRound(context, trigger, 0L)
}

private fun performClaimedRound(context: Context, trigger: AutoTrigger, alarmStart: Long) {
    try {
        val state = ConfigClient.wakeState(context) ?: return
        val id = state.getLong("id")
        if (alarmStart != 0L && alarmStart != id) return
        if (id != 0L) {
            if (renewRunning.get()) {
                ConfigClient.wakePhase(context, id, WakePhase.SKIPPED, "发送任务运行中")
                return
            }
            val kind = WakeKind.valueOf(state.getString("kind") ?: return)
            if (ConfigClient.wakePhase(context, id, WakePhase.PROBING)) performWake(context, id, kind)
        } else if (!state.getBoolean("suppress") && alarmStart == 0L) {
            performRound(context, trigger)
        }
    } catch (t: Throwable) {
        ModLog.e("自动续火花异常", t)
        runCatching { HostTrace.add(context, "执行异常：${t.message ?: t.toString()}") }
    } finally {
        autoRounds.release()
    }
}

private fun performWake(context: Context, id: Long, kind: WakeKind) {
    fun report(phase: WakePhase, message: String = "") = ConfigClient.wakePhase(context, id, phase, message)
    try {
        val test = kind == WakeKind.TEST
        val retry = kind == WakeKind.RETRY
        if (!awaitRoster(context, if (test) "唤醒测试" else "定时任务", id)) {
            report(WakePhase.IM_TIMEOUT, "消息服务未就绪")
            return
        }
        if (!report(WakePhase.READY)) return
        if (kind.pet) {
            val trigger = if (kind == WakeKind.PET_LAST) com.tiantong.spark.app.config.PetBonusTrigger.LAST
                else com.tiantong.spark.app.config.PetBonusTrigger.NIGHT
            val owner = currentRosterOwner()
            val cfg = ConfigClient.read(context)
            if (owner == null || cfg == null || owner != cfg.roster.owner || !trigger.allowed(cfg)) {
                report(WakePhase.SKIPPED, "账号或补领计划已变化")
                return
            }
            val handler = PetWakeBridge.handler
            if (handler == null) {
                report(WakePhase.FAILED, "精灵服务未就绪")
                return
            }
            val result = handler.collect(context, trigger, dayKey(Date(id))) {
                currentRosterOwner() == owner && ConfigClient.wakeState(context)?.getLong("id") == id
            }
            when {
                result == null -> report(WakePhase.SKIPPED, "精灵任务正在运行，稍后再试")
                result.ok -> report(WakePhase.DONE, result.message)
                result.partial -> report(WakePhase.PARTIAL, result.message)
                else -> report(WakePhase.FAILED, result.message)
            }
            return
        }
        if (test) {
            report(WakePhase.DONE, "模块已响应，消息服务已就绪，未发送")
            return
        }
        val full = refreshSnapshot(context)
        val owner = full.fetched?.owner
        if (!full.ok || owner == null || owner != currentRosterOwner()) {
            report(WakePhase.FAILED, if (!full.ok) full.detail else "账号变化，已停止")
            return
        }
        if (!report(WakePhase.SENDING)) {
            report(WakePhase.SKIPPED, "已取消或超过发送时段")
            return
        }
        val summary = if (retry) runRetryRound(context, full)
            else runRenew(context, respectEnabled = true, expectedOwner = owner, prepared = full)
        if (summary == null || !summary.optBoolean("ok") || owner != currentRosterOwner()) {
            report(WakePhase.FAILED, summary?.optString("error").orEmpty().ifBlank { "账号或补发状态变化" })
            return
        }
        val sent = summary.optJSONArray("sent")?.length() ?: 0
        val failed = summary.optJSONArray("failed")?.length() ?: 0
        val skipped = summary.optJSONArray("skipped")?.length() ?: 0
        val result = "已发 $sent · 跳过 $skipped · 失败 $failed"
        val day = summary.optString("today", dayKey())
        if (!markRunDay(context, day)) {
            report(WakePhase.FAILED, "记账未确认，暂停重试")
            return
        }
        lastAutoRunMs = System.currentTimeMillis()
        HostTrace.add(context, (if (retry) "补发" else "定时") + "结果：" + result)
        report(if (failed > 0) WakePhase.PARTIAL else WakePhase.DONE, result)
    } catch (t: Throwable) {
        report(WakePhase.FAILED, "任务异常：${t.javaClass.simpleName}")
        ModLog.e("定时任务执行失败", t)
    }
}

private fun performRound(context: Context, trigger: AutoTrigger) {
    val now = System.currentTimeMillis()
    val today = dayKey()
    if (trigger == AutoTrigger.DAY && lastRunDay(context) == today) return
    val cfg = ConfigClient.read(context) ?: return
    if (!cfg.enabled) return
    if (trigger != AutoTrigger.ALARM && !shouldCheckNow(cfg)) return
    if (trigger == AutoTrigger.FOREGROUND) {
        if (now - lastForegroundScanMs < FOREGROUND_SCAN_INTERVAL_MS ||
            now - lastAutoRunMs < FOREGROUND_SCAN_AFTER_AUTO_MS || renewRunning.get()) return
        lastForegroundScanMs = now
    }

    val startup = trigger == AutoTrigger.START
    val alarm = trigger == AutoTrigger.ALARM
    val dayRound = trigger == AutoTrigger.DAY
    if (startup || alarm) {
        wakeModule(context)
        val label = if (startup) "启动" else "AUTO_RUN"
        if (startup) HostTrace.start(context, "$label：探测 IM 就绪")
        else HostTrace.add(context, "收到 AUTO_RUN：开始探测 IM")
        if (!awaitRoster(context, label)) return
    }
    val full = if (dayRound) pushSnapshotToModule(context) else refreshSnapshot(context)
    if (!full.ok) {
        lastSnapshotFailMs = System.currentTimeMillis()
        HostTrace.add(context, "刷新失败，保留原名单：${full.detail}")
        if (trigger == AutoTrigger.FOREGROUND) return
    }
    val guard = ConfigClient.wakeState(context) ?: return
    if (guard.getLong("id") != 0L || guard.getBoolean("suppress")) return
    val summary = runRenew(context, respectEnabled = true, expectedOwner = full.fetched?.owner, prepared = full)
    if (full.fetched?.owner?.let { it != currentRosterOwner() } == true) {
        HostTrace.add(context, "账号已变化，略过本轮完成标记")
        return
    }
    if (summary.optBoolean("ok")) {
        val day = summary.optString("today", today)
        markRunDay(context, day)
        lastAutoRunMs = System.currentTimeMillis()
        val line = "续火花" +
            "结果：已发 ${summary.optJSONArray("sent")?.length() ?: 0} / " +
            "跳过 ${summary.optJSONArray("skipped")?.length() ?: 0} / " +
            "失败 ${summary.optJSONArray("failed")?.length() ?: 0}"
        HostTrace.add(context, line)
        ModLog.i(line)
    } else {
        val reason = summary.optString("error").ifBlank { "未知原因" }
        HostTrace.add(context, "续火花未执行：$reason")
        if (startup) DouToastHelper.show(context, "（${ModuleIdentity.displayName(context)}：$reason）")
    }
    if (alarm || dayRound || (trigger == AutoTrigger.FOREGROUND && cfg.lastAutoDay != today)) {
        pushSnapshotToModule(context, attempts = 2, syncMedia = true)
    }
}

private fun awaitRoster(context: Context, label: String, id: Long = 0L): Boolean {
    for (attempt in 1..MAX_ATTEMPTS) {
        if (id != 0L && ConfigClient.wakeState(context)?.getLong("id") != id) return false
        val outcome = probeRoster()
        if (outcome.ok) return true
        if (attempt % 4 == 0) HostTrace.add(context, "$label 第 $attempt 次探测未就绪：${outcome.detail}")
        if (attempt < MAX_ATTEMPTS) Thread.sleep(if (attempt <= 3) 800L else RETRY_DELAY_MS)
    }
    HostTrace.add(context, "$label：探测 $MAX_ATTEMPTS 次仍未就绪，本次跳过")
    if (id == 0L) DouToastHelper.show(context, "（${ModuleIdentity.displayName(context)}：IM 未就绪，本次已跳过）")
    return false
}

private fun runRetryRound(context: Context, full: RefreshOutcome): org.json.JSONObject? {
    val cfg = ConfigClient.read(context) ?: return null
    if (!cfg.retryEnabled || !cfg.retryPending || cfg.roster.owner != currentRosterOwner()) return null
    val ids = pendingRetryIds(cfg)
    if (!ConfigClient.consumeRetry(context, cfg.roster.owner)) return error("补发标记未能清除，已暂停")
    if (ids.isEmpty()) {
        HostTrace.add(context, "补发：没有仍未点亮的会话，跳过")
        return org.json.JSONObject().put("ok", true)
    }
    return runRenew(
        context, respectEnabled = true, only = ids, expectedOwner = cfg.roster.owner,
        ignoreSentToday = true, repeatCount = cfg.retryRepeatCount.coerceAtLeast(1), prepared = full,
    )
}

private fun pendingRetryIds(config: SparkConfig): Set<String> {
    val today = dayKey(Date())
    val result = LinkedHashSet<String>()
    config.snapshots.forEach { snapshot ->
        val sentToday = config.sentDays[snapshot.conversationId] == today
        if (sentToday && snapshot.confirmed && snapshot.state in 2..3) result.add(snapshot.conversationId)
    }
    return result
}
