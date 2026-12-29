package com.tiantong.spark.host.bridge

import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.script.EmptyResultException
import com.tiantong.spark.app.script.SparkScriptEngine
import com.tiantong.spark.host.im.ImMsgBridge
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean
import com.tiantong.spark.app.config.model.SandboxVar
import com.tiantong.spark.app.script.TemplateVarPrelude
import com.tiantong.spark.core.DouToastHelper

fun sendNowAndNotify(
    context: Context,
    targets: List<String>,
    toast: Boolean = false,
    expectedOwner: String? = null,
): String {
    wakeModule(context)
    val summary = runRenew(
        context, respectEnabled = false, only = targets.toSet(), ignoreSentToday = true,
        expectedOwner = expectedOwner,
    )

    pushSnapshotToModule(context, attempts = 2, syncMedia = true)
    val line =
        if (summary.optBoolean("ok")) {
            val sent = summary.optJSONArray("sent")
            val skipped = summary.optJSONArray("skipped")
            val failed = summary.optJSONArray("failed")
            "手动发送：已发 ${sent?.length() ?: 0} / 跳过 ${skipped?.length() ?: 0} / 失败 ${failed?.length() ?: 0}" +
                detailOf(sent, "已发") + detailOf(skipped, "跳过") + detailOf(failed, "失败")
        } else {
            "手动发送未执行：${summary.optString("error")}"
        }
    HostTrace.add(context, line)
    ModLog.i(line)
    if (toast) {
        val brief = line.lineSequence().first()
        runCatching { Toast.makeText(context, brief, Toast.LENGTH_LONG).show() }
    }
    runCatching {
        context.sendBroadcast(
            Intent(ConfigContract.ACTION_SEND_DONE).putExtra(ConfigContract.EXTRA_SUMMARY, line),
        )
    }.onFailure { ModLog.e("发送结果广播失败", it) }
    return line
}

fun manualSendInPlace(context: Context) {
    Thread({ sendNowAndNotify(context, emptyList(), toast = true) }, "spark-send-now")
        .apply { isDaemon = true }
        .start()
}

internal fun detailOf(
    items: JSONArray?,
    label: String,
): String {
    if (items == null || items.length() == 0) return ""
    val names =
        (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val name = item.optString("name").ifBlank { item.optString("conversationId").takeLast(6) }
            val reason = item.optString("reason").ifBlank { item.optString("error") }
            if (reason.isBlank()) name else "$name（$reason）"
        }
    return if (names.isEmpty()) "" else "\n$label：" + names.joinToString("、")
}

internal val renewRunning = java.util.concurrent.atomic.AtomicBoolean(false)

private const val WAIT_FOR_PREVIOUS_MS = 120_000L

private const val QUEUE_POLL_MS = 200L

fun runRenew(
    context: Context,
    respectEnabled: Boolean,
    only: Set<String> = emptySet(),
    ignoreSentToday: Boolean = false,
    repeatCount: Int = 1,
    expectedOwner: String? = null,
    prepared: RefreshOutcome? = null,
): JSONObject {

    val waitUntil = System.currentTimeMillis() + WAIT_FOR_PREVIOUS_MS
    var fresh = prepared
    while (!renewRunning.compareAndSet(false, true)) {
        fresh = null
        if (System.currentTimeMillis() >= waitUntil) return error("上一轮还在发送，请稍候再试")
        runCatching { Thread.sleep(QUEUE_POLL_MS) }
    }
    return try {
        runRenewLocked(context, respectEnabled, only, ignoreSentToday, repeatCount, expectedOwner, fresh)
    } finally {
        renewRunning.set(false)
    }
}

internal fun runRenewLocked(
    context: Context,
    respectEnabled: Boolean,
    only: Set<String> = emptySet(),
    ignoreSentToday: Boolean = false,
    repeatCount: Int = 1,
    expectedOwner: String? = null,
    prepared: RefreshOutcome? = null,
): JSONObject {
    val owner = currentRosterOwner() ?: return error("未登录")
    if (expectedOwner != null && expectedOwner != owner) return error("账号已变化，请先刷新名单")
    val journal = SentJournal.get(context)
    if (!journal.recover(owner)) return error("上轮发送记账尚未确认，已暂停发送")
    val config = ConfigClient.read(context) ?: return error("配置读取失败（模块未安装或未启用）")
    if (respectEnabled && !config.enabled) return error("总开关未开启")
    if (config.roster.owner != owner || currentRosterOwner() != owner) {
        return error("账号已变化，请先刷新名单")
    }

    val fetched = prepared?.takeIf { it.ok }?.fetched?.takeIf {
        respectEnabled && it.reusable(owner, dayKey(), android.os.SystemClock.elapsedRealtime())
    } ?: loadConversationsStable(owner = owner)
    if (currentRosterOwner() != owner) return error("账号已变化，已停止发送")
    val conversations =
        fetched.conversations ?: return error(fetched.error.ifBlank { "会话列表获取失败（IM 未初始化或链路变动）" })
    if (conversations.length() == 0) return error("会话列表还没加载完（0 条），稍后再试")
    if (respectEnabled && !fetched.stable && fetched.stableIds.isEmpty()) return error("会话仍在加载，本轮暂缓自动发送")
    val scope = if (fetched.stable) "列表稳定" else "逐项稳定 ${fetched.stableIds.size} 条"
    HostTrace.add(context, "续火花读取会话：${conversations.length()} 条（$scope）")
    val today = dayKey(Date())

    val sentDaysNow = config.sentDays.toMutableMap()
    val pendingMarkSent = mutableListOf<String>()

    val sent = JSONArray()
    val skipped = JSONArray()
    val failed = JSONArray()
    fun result() = JSONObject()
        .put("ok", true)
        .put("today", today)
        .put("sent", sent)
        .put("skipped", skipped)
        .put("failed", failed)

    val pendingSandbox = mutableListOf<com.tiantong.spark.app.config.model.SandboxVar>()
    val pendingSandboxDeletes = mutableListOf<Pair<String, String>>()
    val macroOps = mutableListOf<SparkScriptEngine.MacroOp>()

    val candidates = mutableListOf<JSONObject>()
    for (index in 0 until conversations.length()) {
        val conversation = conversations.optJSONObject(index) ?: continue
        val conversationId = conversation.optString("conversationId")
        if (conversationId.isBlank() || (only.isNotEmpty() && conversationId !in only)) continue
        if ((respectEnabled || only.isEmpty()) && !fetched.verified(conversationId)) continue
        if (respectEnabled) {
            if (!config.canAutoSend(conversation, retry = only.isNotEmpty())) continue
        } else if (only.isEmpty() && !config.canAutoSend(conversation, retry = false)) continue
        candidates += conversation
    }

    if ((respectEnabled || only.isEmpty()) && !config.inSendWindow()) {
        HostTrace.add(context, "不在发送时段，跳过本轮")
        com.tiantong.spark.core.DouToastHelper.show(context, "（不在发送时段，跳过）")
        return result()
    }

    HostTrace.add(context, "待发 ${candidates.size} 个")
    if (candidates.isEmpty()) {
        val sentTodayCount = config.sentDays.count { it.value == today }
        val hint =
            if (sentTodayCount > 0) {
                "（今日已完成：已发 $sentTodayCount 个）"
            } else {
                "（今天没有需要续火花的会话）"
            }
        com.tiantong.spark.core.DouToastHelper.show(context, hint)
        return result()
    }

    val waitingReply =
        candidates.count { conv ->
            val spark = conv.optJSONObject("spark")
            config.sentDays[conv.optString("conversationId")] == today &&
                spark != null &&
                spark.optInt("state", -1) in 2..3
        }
    val toSend = candidates.count { config.sentDays[it.optString("conversationId")] != today }
    HostTrace.add(context, "待发 $toSend 个，待对方回复 $waitingReply 个")

    if (toSend > 0 || waitingReply > 0) {
        val pendingHint =
            if (waitingReply == 0) {
                "（待发 $toSend 个）"
            } else {
                "（待发 $toSend 个 · 待对方回复 $waitingReply 个）"
            }
        com.tiantong.spark.core.DouToastHelper.show(context, pendingHint)
    }

    val sentThisRun = mutableSetOf<String>()
    val sendTimeoutSec = config.renewRules.sendTimeoutSec.coerceIn(3, 120)
    val maxConsecutiveFailures = config.renewRules.maxConsecutiveFailures.coerceAtLeast(0)
    var consecutiveFailures = 0
    var sendAttempts = 0
    var abortedReason = ""
    var recorded = true
    try {
        for (conversation in candidates) {
            val isGroup = conversation.optBoolean("isGroup")
            val conversationId = conversation.optString("conversationId")
            if (!sentThisRun.add(conversationId)) continue

            val alreadySentToday = !ignoreSentToday && sentDaysNow[conversationId] == today
            if (alreadySentToday) {
                skipped.put(JSONObject().put("conversationId", conversationId).put("reason", "今日已发送"))
                continue
            }

            val name = displayName(conversation)
            val script = scriptFor(config, conversationId)
            if (script.isEmpty()) {

                skipped.put(JSONObject().put("conversationId", conversationId).put("name", name).put("reason", "没有文案"))
                continue
            }
            val spark = conversation.optJSONObject("spark")
            val rendered =
                runCatching {
                    SparkScriptEngine.renderFull(
                        com.tiantong.spark.app.script.TemplateVarPrelude.of(
                            config.templateVarsFor(conversationId),
                        ) + script,
                        buildVariables(conversation, spark),
                        sandboxEnv(context, config, conversationId, conversations, only, ignoreSentToday),
                        templateNameOf(config, conversationId),
                        parentTemplateNameOf(config, conversationId),
                    )
                }
                    .getOrElse { error ->
                        if (error is EmptyResultException) {

                            skipped.put(
                                JSONObject().put("conversationId", conversationId).put("name", name)
                                    .put("reason", "没有内容"),
                            )
                            fireResultCallbacks(
                                error.callbacks, conversationId, SparkScriptEngine.SEND_SKIPPED, "没有内容",
                                pendingSandbox, pendingSandboxDeletes, macroOps,
                            )
                        } else {
                            failed.put(
                                JSONObject().put("conversationId", conversationId).put("name", name)
                                    .put("error", error.message ?: error.toString()),
                            )
                        }
                        continue
                    }
            pendingSandbox.addAll(rendered.sandboxWrites)
            pendingSandboxDeletes.addAll(rendered.sandboxDeletes.map { it.owner to it.key })

            macroOps +=
                rendered.macroOps.map { op -> if (op.targetId.isBlank()) op.copy(targetId = conversationId) else op }
            val text = rendered.text

            val segments =
                rendered.segments.ifEmpty { listOf(SparkScriptEngine.SendSegment("text", text = text)) }
            val segResults = JSONArray()
            var sentAny = false
            var allOk = true
            var firstReason = ""
            var lastMsgId = 0L

            if (sendAttempts > 0) {
                val gapMs = randomGapMs(config.renewRules.sendGapMinSec, config.renewRules.sendGapMaxSec)
                if (gapMs > 0) Thread.sleep(gapMs)
            }
            sendAttempts++

            repeat(repeatCount.coerceAtLeast(1)) {
            segments.forEach { seg ->
                if (currentRosterOwner() != owner) {
                    return error("账号已变化，已停止发送")
                }
                val ok: Boolean
                val errorText: String
                if (seg.kind == "text") {
                    val outcome =
                        runCatching { JSONObject(ImMsgBridge.sendTextJson(conversationId, seg.text, 0L, "", sendTimeoutSec)) }.getOrNull()
                    ok = outcome != null && outcome.optBoolean("ok")
                    errorText = outcome?.optString("error").orEmpty().ifBlank { "发送失败" }
                    if (ok) lastMsgId = outcome?.optLong("msgId") ?: lastMsgId
                    segResults.put(
                        JSONObject().put("handle", seg.handle).put("kind", "text").put("ok", ok)
                            .put("reason", if (ok) "" else errorText),
                    )
                } else {
                    val content = emojiContentFor(context, seg.name)
                    if (content == null) {
                        ok = false
                        errorText = "未知表情: ${seg.name}"
                        segResults.put(
                            JSONObject().put("handle", seg.handle).put("kind", "emoji").put("ok", false)
                                .put("name", seg.name).put("reason", errorText),
                        )
                    } else {
                        val outcome =
                            runCatching { JSONObject(ImMsgBridge.sendEmojiJson(conversationId, content, sendTimeoutSec)) }.getOrNull()
                        ok = outcome != null && outcome.optBoolean("ok")
                        errorText = outcome?.optString("error").orEmpty().ifBlank { "表情发送失败" }
                        if (ok) lastMsgId = outcome?.optLong("msgId") ?: lastMsgId
                        segResults.put(
                            JSONObject().put("handle", seg.handle).put("kind", "emoji").put("ok", ok)
                                .put("name", seg.name).put("reason", if (ok) "" else errorText),
                        )
                    }
                }
                if (ok) sentAny = true else {
                    allOk = false
                    if (firstReason.isEmpty()) firstReason = errorText
                }
            }
            }
            val success = allOk && sentAny
            val reason = if (success) "" else firstReason.ifBlank { "发送失败" }
            fireResultCallbacks(
                rendered.callbacks,
                conversationId,
                if (success) SparkScriptEngine.SEND_SUCCEED else SparkScriptEngine.SEND_FAILED,
                reason,
                pendingSandbox,
                pendingSandboxDeletes,
                macroOps,
                segmentsJson = segResults.toString(),
            )
            if (success) {
                sentDaysNow[conversationId] = today
                pendingMarkSent += conversationId
                sent.put(
                    JSONObject().put("conversationId", conversationId).put("name", name)
                        .put("text", text).put("msgId", lastMsgId)
                        .put("segments", segResults.length()),
                )
            } else {
                failed.put(
                    JSONObject().put("conversationId", conversationId).put("name", name)
                        .put("error", reason.ifBlank { "发送失败" })
                        .put("segments", segResults),
                )
            }
            if (success) {
                if (pendingMarkSent.size >= MARK_SENT_BATCH && !journal.flush(owner, today, pendingMarkSent)) {
                    recorded = false
                    abortedReason = "已发送但记账失败，暂停后续发送"
                    break
                }
                consecutiveFailures = 0
            } else {
                consecutiveFailures++
                if (maxConsecutiveFailures > 0 && consecutiveFailures >= maxConsecutiveFailures) {
                    abortedReason = "连续失败 $consecutiveFailures 次，已中止本轮"
                    HostTrace.add(context, abortedReason)
                    break
                }
            }
        }
    } finally {
        if (recorded) recorded = journal.flush(owner, today, pendingMarkSent)
    }

    if (abortedReason.isNotEmpty()) failed.put(JSONObject().put("aborted", abortedReason))
    applyScriptMutations(context, config, pendingSandbox, pendingSandboxDeletes, macroOps)
    if (!recorded) {
        val reason = "已发送但记账失败，已暂停发送，请勿重复操作"
        HostTrace.add(context, reason)
        return result().put("ok", false).put("error", reason)
    }
    val skippedCount = skipped.length()
    val sentCount = sent.length()
    val failedCount = failed.length()

    val name = ModuleIdentity.displayName(context)
    val text =
        when {
            sentCount > 0 ->
                "（$name：已发 $sentCount 个" +
                    (if (skippedCount > 0) "，跳过 $skippedCount 个" else "") +
                    (if (failedCount > 0) "，失败 $failedCount 个" else "") + "）"
            failedCount > 0 -> "（$name：$failedCount 个发送失败，其余今天已发）"
            skippedCount > 0 -> "（今天这 $skippedCount 个都发过了，等对方回）"
            else -> "（今天没有需要续火花的会话）"
        }
    com.tiantong.spark.core.DouToastHelper.show(context, text)

    return result()
}

private const val MARK_SENT_BATCH = 8

private fun randomGapMs(
    minSec: Int,
    maxSec: Int,
): Long {
    val min = minSec.coerceAtLeast(0)
    val max = maxSec.coerceAtLeast(min)
    if (max <= 0) return 0L
    return kotlin.random.Random.nextLong(min * 1_000L, max * 1_000L + 1L)
}
