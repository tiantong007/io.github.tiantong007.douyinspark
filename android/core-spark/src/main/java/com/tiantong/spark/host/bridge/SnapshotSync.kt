package com.tiantong.spark.host.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.host.im.AvatarCache
import com.tiantong.spark.host.im.EmojiImageCache
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.host.im.ImBridge
import com.tiantong.spark.host.im.HostEmojiCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private val refreshReceiverInstalled = AtomicBoolean(false)

private var refreshReceiver: BroadcastReceiver? = null

fun refreshSnapshot(context: Context, light: Boolean = false, syncMedia: Boolean = false): RefreshOutcome {
    val fetched = loadConversationsStable(light = light, budgetMs = CONV_STABLE_REFRESH_BUDGET_MS)
    val conversations = fetched.conversations ?: return RefreshOutcome(false, fetched.error)
    if (conversations.length() == 0) return RefreshOutcome(false, "IM 会话列表为空（还没加载完）")
    val now = System.currentTimeMillis()
    val snapshots = mutableListOf<ConversationSnapshot>()
    for (index in 0 until conversations.length()) {
        val conversation = conversations.optJSONObject(index) ?: continue
        val spark = conversation.optJSONObject("spark")
        snapshots +=
            ConversationSnapshot(
                conversationId = conversation.optString("conversationId"),
                name = conversation.optString("name"),
                remark = conversation.optString("remarkName"),
                avatar = conversation.optString("peerAvatar"),
                peerUid = conversation.optString("peerUid"),
                days = spark?.optInt("days") ?: 0,
                state = spark?.optInt("state", -1) ?: -1,
                stateText = spark?.optString("stateText") ?: "",
                recoverDays = spark?.optInt("recoverDays") ?: 0,
                recoverNeedDays = spark?.optInt("recoverNeedDays") ?: 0,
                flameText = spark?.optString("flameText") ?: "",
                expireText = spark?.optString("expireText") ?: "",
                hasSpark = spark?.optBoolean("hasSpark") == true,
                needsRenewal = spark?.optBoolean("needsRenewal") == true,
                petElf = spark?.optBoolean("petElf") == true,
                isGroup = conversation.optBoolean("isGroup"),
                updatedAt = now,
            )
    }
    val enriched = withCloseness(context, snapshots)
    traceConversations(context, fetched)
    val written = ConfigClient.putSnapshots(context, enriched)
    if (!written) return RefreshOutcome(false, "快照写入配置失败（跨进程通道不可用）")

    if (syncMedia) {
        runCatching {

            AvatarCache.sync(
                context,
                snapshots
                    .map { it.peerUid.ifBlank { it.conversationId } to it.avatar }
                    .filter { it.first.isNotBlank() && it.second.isNotBlank() },
            )
        }.onFailure { ModLog.w("头像同步失败", it) }

        runCatching {
            EmojiImageCache.sync(context, HostEmojiCatalog.items(context).map { it.name to it.staticUrl })
        }.onFailure { ModLog.w("表情图同步失败", it) }
    }

    ConfigClient.prune(context, now)
    return RefreshOutcome(true, "${snapshots.size} 个会话")
}

fun installRefreshReceiver(context: Context) {
    if (!refreshReceiverInstalled.compareAndSet(false, true)) return
    val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                received: Context?,
                intent: Intent?,
            ) {
                val action = intent?.action
                ConfigClient.touchHost(context, System.currentTimeMillis())
                when (action) {
                    ConfigContract.ACTION_PING_HOST -> {

                        runCatching { context.sendBroadcast(Intent(ConfigContract.ACTION_HOST_ALIVE)) }
                            .onFailure { ModLog.e("探活回执发送失败", it) }
                    }

                    ConfigContract.ACTION_SEND_NOW -> {
                        val targets = intent.getStringArrayListExtra(ConfigContract.EXTRA_TARGETS)
                            ?: intent.getStringArrayExtra(ConfigContract.EXTRA_TARGETS)?.toList()
                        if (targets.isNullOrEmpty()) {
                            HostTrace.add(context, "手动发送被拒：未指定目标（避免误触发全量）")
                        } else {
                            Thread({ sendNowAndNotify(context, targets) }, "spark-send").apply { isDaemon = true }.start()
                        }
                    }

                    ConfigContract.ACTION_AUTO_RUN -> {

                        Thread({ runAutoRound(context) }, "spark-auto-run").apply { isDaemon = true }.start()
                    }

                    else -> Thread({ refreshAndNotify(context) }, "spark-refresh").apply { isDaemon = true }.start()
                }
            }
        }
    refreshReceiver = receiver
    val filter =
        IntentFilter().apply {
            addAction(ConfigContract.ACTION_REFRESH_SNAPSHOT)
            addAction(ConfigContract.ACTION_SEND_NOW)
            addAction(ConfigContract.ACTION_AUTO_RUN)
            addAction(ConfigContract.ACTION_PING_HOST)
        }
    runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }.onFailure { ModLog.e("刷新会话广播注册失败", it) }
}

internal fun refreshAndNotify(context: Context) {
    wakeModule(context)
    val outcome = refreshSnapshot(context, syncMedia = true)
    HostTrace.add(context, if (outcome.ok) "手动刷新成功：${outcome.detail}" else "手动刷新失败：${outcome.detail}")
    if (!outcome.ok) return
    runCatching { context.sendBroadcast(Intent(ConfigContract.ACTION_SNAPSHOT_UPDATED)) }
        .onFailure { ModLog.e("快照更新广播发送失败", it) }
}

internal fun runAutoRound(context: Context) {
    if (renewRunning.get()) return
    Thread(
        {
            wakeModule(context)
            HostTrace.add(context, "收到 AUTO_RUN：开始探测 IM")
            var attempt = 0
            var outcome = refreshSnapshot(context, light = true)
            while (!outcome.ok && attempt < MAX_ATTEMPTS) {
                attempt++
                if (attempt % 4 == 0) HostTrace.add(context, "AUTO_RUN 第 $attempt 次探测未就绪：${outcome.detail}")
                Thread.sleep(RETRY_DELAY_MS)
                outcome = refreshSnapshot(context, light = true)
            }
            if (!outcome.ok) {
                HostTrace.add(context, "AUTO_RUN 探测 $MAX_ATTEMPTS 次仍未就绪，本次跳过")
                return@Thread
            }
            refreshSnapshot(context)
            val summary = runRenew(context, respectEnabled = true)
            if (summary.optBoolean("ok")) {
                markRunDay(context, dayKey())
                lastAutoRunMs = System.currentTimeMillis()
                val sent = summary.optJSONArray("sent")?.length() ?: 0
                HostTrace.add(context, "AUTO_RUN 完成：已发 $sent 个")
            } else {
                HostTrace.add(context, "AUTO_RUN 未执行：${summary.optString("error").ifBlank { "未知原因" }}")
            }
            pushSnapshotToModule(context, attempts = 2, syncMedia = true)
        },
        "spark-auto-run",
    ).apply { isDaemon = true }.start()
}

@Volatile
private var lastSnapshotPushMs = 0L

@Volatile
private var lastForegroundScanMs = 0L

internal fun scanOnForeground(context: Context) {
    val now = System.currentTimeMillis()

    if (!shouldCheckNow(context)) return
    if (now - lastForegroundScanMs < FOREGROUND_SCAN_INTERVAL_MS) return
    if (now - lastAutoRunMs < FOREGROUND_SCAN_AFTER_AUTO_MS) return
    lastForegroundScanMs = now
    if (renewRunning.get()) return
    val outcome = refreshSnapshot(context)
    if (!outcome.ok) return
    val summary = runRenew(context, respectEnabled = true)
    if (summary.optBoolean("ok")) lastAutoRunMs = System.currentTimeMillis()
}

internal fun pushSnapshotIfStale(context: Context) {
    val now = System.currentTimeMillis()
    if (now - lastSnapshotPushMs < SNAPSHOT_PUSH_INTERVAL_MS) return
    lastSnapshotPushMs = now
    pushSnapshotToModule(context, attempts = 3, syncMedia = true)
}

internal fun pushSnapshotToModule(
    context: Context,
    attempts: Int = 6,
    syncMedia: Boolean = false,
): Boolean {
    wakeModule(context)
    var attempt = 0
    while (true) {
        val outcome = refreshSnapshot(context, syncMedia = syncMedia)
        if (outcome.ok) {
            HostTrace.add(context, "快照已同步到 App：${outcome.detail}")
            return true
        }
        attempt++
        if (attempt >= attempts) {
            HostTrace.add(context, "快照同步失败：${outcome.detail}")
            return false
        }
        runCatching { Thread.sleep(RETRY_DELAY_MS) }
    }
}

internal fun loadConversations(): JSONArray? = fetchConversations().conversations

internal fun loadConversationsStable(
    light: Boolean = false,
    budgetMs: Long = CONV_STABLE_BUDGET_MS,
): Fetched {
    var prevIds: Set<String>? = null
    var prevSpark = -1
    val deadline = System.currentTimeMillis() + budgetMs
    while (true) {
        val convs = fetchConversations(light = true).conversations
        if (convs != null && convs.length() > 0) {
            val ids = HashSet<String>()
            var spark = 0
            for (i in 0 until convs.length()) {
                val c = convs.optJSONObject(i) ?: continue
                val id = c.optString("conversationId")
                if (id.isNotEmpty()) ids.add(id)
                if (c.has("spark")) spark++
            }
            val stable = ids == prevIds && spark == prevSpark
            prevIds = ids
            prevSpark = spark
            if (stable) break
        }
        if (System.currentTimeMillis() >= deadline) break
        Thread.sleep(CONV_STABLE_SAMPLE_MS)
    }
    return fetchConversations(light = light)
}

internal fun traceConversations(
    context: Context,
    fetched: Fetched,
) {
    val conversations = fetched.conversations ?: return
    var sparkPresent = 0
    for (index in 0 until conversations.length()) {
        if (conversations.optJSONObject(index)?.has("spark") == true) sparkPresent++
    }
    HostTrace.add(
        context,
        "IM 会话 ${fetched.total} 条，进入快照的 ${conversations.length()} 条，其中带火花数据 $sparkPresent 条",
    )
    for (index in 0 until conversations.length()) {
        val conversation = conversations.optJSONObject(index) ?: continue
        val name = conversation.optString("remarkName").ifBlank { conversation.optString("name") }
        val spark = conversation.optJSONObject("spark")
        val summary =
            if (spark == null) {
                "无火花数据"
            } else {
                "hasSpark=${spark.optBoolean("hasSpark")} state=${spark.optInt("state", -1)} " +
                    "days=${spark.optInt("days")} text=${spark.optString("stateText")} " +
                    "level=${spark.optString("level")} start=${spark.optLong("start")} end=${spark.optLong("end")} " +
                    "petElf=${spark.optBoolean("petElf")} relation=${spark.optString("relationType")} " +
                    "effect=${spark.optString("effectKind")}"
            }
        HostTrace.add(context, "$name · $summary")
        spark?.optString("raw")?.takeIf { it.isNotBlank() }?.let { raw ->
            HostTrace.add(context, "raw[$name]=${raw.take(700)}")
        }
    }
}

internal class Fetched(
    val conversations: JSONArray?,
    val error: String,
    val total: Int = 0,
)

internal fun fetchConversations(light: Boolean = false): Fetched =
    runCatching {
        val json =
            JSONObject(
                ImBridge.getConversationsJson(DEFAULT_LIMIT, withSpark = true, resolveUsers = !light),
            )
        if (json.optBoolean("ok")) {
            Fetched(json.optJSONArray("conversations"), "", json.optInt("total"))
        } else {
            Fetched(null, json.optString("error").ifBlank { "会话列表读取失败" })
        }
    }.getOrElse { Fetched(null, it.message ?: it.toString()) }

private fun withCloseness(
    context: Context,
    snapshots: List<ConversationSnapshot>,
): List<ConversationSnapshot> {
    val wanted = snapshots.filter { it.petElf }.map { it.conversationId }.toSet()
    if (wanted.isEmpty()) return snapshots
    val found = PetElfBridge.closeness(context, wanted)
    if (found.isEmpty()) return snapshots
    return snapshots.map { snapshot ->
        val closeness = found[snapshot.conversationId] ?: return@map snapshot
        snapshot.copy(
            petLevel = closeness.level,
            petCloseness = closeness.closeness,
            petClosenessTarget = closeness.target,
        )
    }
}
