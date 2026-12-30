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
import com.tiantong.spark.host.account.AccountBridge
import com.tiantong.spark.host.im.HostEmojiCatalog
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private val refreshReceiverInstalled = AtomicBoolean(false)

private var refreshReceiver: BroadcastReceiver? = null

private val rosterFlight = RosterFlight<RefreshOutcome>()
private val sampling = Any()
private val retryScheduled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
private val mediaRequested = java.util.concurrent.atomic.AtomicReference<String?>(null)
private val mediaWorker = java.util.concurrent.ThreadPoolExecutor(
    1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(1),
    java.util.concurrent.ThreadFactory { task -> Thread(task, "spark-roster-media").apply { isDaemon = true } },
    java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy(),
).apply { allowCoreThreadTimeOut(true) }

private fun notifyRoster(context: Context, progress: String? = null, failed: Boolean = false) {
    runCatching {
        val intent = Intent(ConfigContract.ACTION_SNAPSHOT_UPDATED).setPackage(ModuleIdentity.packageName)
        if (progress != null) intent.putExtra(ConfigContract.EXTRA_SYNC_STATUS, progress)
        if (failed) intent.putExtra(ConfigContract.EXTRA_SYNC_FAILED, true)
        context.sendBroadcast(intent)
    }.onFailure { ModLog.w("通知模块更新名单失败", it) }
}

internal fun probeRoster(): RefreshOutcome = synchronized(sampling) {
    val owner = currentRosterOwner() ?: return@synchronized RefreshOutcome(false, "未登录")
    val read = fetchConversations(owner, light = true)
    val ready = (read.conversations?.length() ?: 0) > 0
    RefreshOutcome(ready, if (ready) "IM 已就绪" else read.error.ifBlank { "会话尚未加载" })
}

fun refreshSnapshot(context: Context, syncMedia: Boolean = false): RefreshOutcome =
    syncRoster(context, syncMedia, retry = true)

private fun syncRoster(context: Context, syncMedia: Boolean, retry: Boolean): RefreshOutcome {
    val owner = currentRosterOwner()
    if (owner == null) {
        notifyRoster(context, "未登录，保留上次名单", failed = true)
        return RefreshOutcome(false, "未登录")
    }
    if (syncMedia) mediaRequested.set(owner)
    return runCatching {
        rosterFlight.join(owner) {
            val outcome = runCatching {
                check(currentRosterOwner() == owner)
                notifyRoster(context, "正在同步会话…")
                val result = collectRoster(context, owner)
                if (retry && result.review > 0 && retryScheduled.add(owner)) {
                    Thread({
                        try {
                            Thread.sleep(15_000L)
                            val latest = ConfigClient.read(context)
                            if (latest?.roster?.owner == owner && latest.reviewIds.isNotEmpty() &&
                                currentRosterOwner() == owner) syncRoster(context, false, retry = false)
                        } finally {
                            retryScheduled.remove(owner)
                        }
                    }, "spark-roster-recheck").apply { isDaemon = true }.start()
                }
                result
            }.getOrElse {
                ModLog.w("名单同步未完成", it)
                RefreshOutcome(false, "同步未完成，已保留本地名单")
            }
            if (!outcome.ok) notifyRoster(context, outcome.detail, failed = true)
            outcome
        }
    }.getOrElse { RefreshOutcome(false, "等待同步失败") }
}

private fun collectRoster(context: Context, owner: String): RefreshOutcome {
    val changed = ConfigClient.activateRoster(context, owner)
        ?: return RefreshOutcome(false, "账号名单切换失败，请重试")
    if (changed) notifyRoster(context)
    val fetched = loadConversationsStable(CONV_STABLE_REFRESH_BUDGET_MS, owner) { count ->
        notifyRoster(context, "正在同步，已读取 $count 个会话")
    }
    val conversations = fetched.conversations ?: return RefreshOutcome(false, fetched.error)
    if (conversations.length() == 0) return RefreshOutcome(false, "会话尚未加载，保留上次名单")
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
                sparkKnown = conversation.optBoolean("sparkKnown") && spark != null &&
                    fetched.verified(conversation.optString("conversationId")),
                noSparkSince = if (spark?.optBoolean("absent") == true) now else 0L,
                needsRenewal = spark?.optBoolean("needsRenewal") == true,
                petElf = spark?.optBoolean("petElf") == true,
                isGroup = conversation.optBoolean("isGroup"),
                updatedAt = now,
            )
    }
    val enriched = withCloseness(context, snapshots)
    if (owner != currentRosterOwner()) return RefreshOutcome(false, "账号已变化，请刷新")
    val result = ConfigClient.putSnapshots(context, owner, enriched, fetched.total, fetched.stable)
        ?: return RefreshOutcome(false, "快照写入失败，保留上次名单")
    notifyRoster(context)
    PetWakeBridge.handler?.rosterChanged(context)
    val focus = if (result.review == 0) "火花已同步" else "重点待复核 ${result.review}"
    val scope = if (result.complete) "列表采样稳定" else "部分同步，已保留旧会话"
    val detail = "$focus · IM 原始 ${fetched.total}，读取 ${result.read}，$scope"
    HostTrace.add(context, detail)

    val requested = mediaRequested.get()
    if (requested == owner && mediaRequested.compareAndSet(requested, null)) mediaWorker.execute {
        if (owner != currentRosterOwner()) return@execute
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

    lastSnapshotPushMs = System.currentTimeMillis()
    return RefreshOutcome(true, detail, partial = !result.complete, review = result.review).also {
        it.fetched = fetched
    }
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
                touchHostIfStale(context)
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
                            val expectedOwner = intent.getStringExtra(ConfigContract.EXTRA_ROSTER_OWNER)
                            Thread({ sendNowAndNotify(context, targets, expectedOwner = expectedOwner) }, "spark-send").apply { isDaemon = true }.start()
                        }
                    }

                    ConfigContract.ACTION_AUTO_RUN -> {

                        val wakeId = intent.getLongExtra(ConfigContract.EXTRA_AUTO_START, 0L)
                        if (wakeId > 0L) requestAutoRound(context, AutoTrigger.ALARM, wakeId)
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

fun refreshAndNotify(context: Context) {
    wakeModule(context)
    val outcome = refreshSnapshot(context, syncMedia = true)
    if (!outcome.ok) HostTrace.add(context, "刷新失败：${outcome.detail}")
}

fun runAutoRound(context: Context) {
    requestAutoRound(context, AutoTrigger.ALARM)
}

@Volatile
private var lastSnapshotPushMs = 0L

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
): RefreshOutcome {
    wakeModule(context)
    var attempt = 0
    while (true) {
        val outcome = refreshSnapshot(context, syncMedia = syncMedia)
        if (outcome.ok) {
            HostTrace.add(context, "快照已同步到 App：${outcome.detail}")
            return outcome
        }
        attempt++
        if (attempt >= attempts) {
            HostTrace.add(context, "快照同步失败：${outcome.detail}")
            return outcome
        }
        runCatching { Thread.sleep(RETRY_DELAY_MS) }
    }
}

internal fun currentRosterOwner(): String? =
    AccountBridge.getCurrentUserId()?.takeIf { it.isNotBlank() && it != "0" }

internal data class Fetched(
    val conversations: JSONArray?,
    val error: String,
    val total: Int = 0,
    val owner: String = "",
    val stable: Boolean = false,
    val stableIds: Set<String> = emptySet(),
    val sampledAt: Long = -1L,
    val sampledDay: String = "",
) {
    fun reusable(expected: String, today: String, now: Long): Boolean =
        (stable || stableIds.isNotEmpty()) && owner == expected && sampledDay == today && sampledAt >= 0L &&
            now - sampledAt in 0L..CONV_STABLE_SAMPLE_MS

    fun verified(id: String) = stable || id in stableIds

    fun sample(requireAll: Boolean = true): Map<String, String>? {
        val rows = conversations ?: return null
        if (rows.length() == 0 || (requireAll && rows.length() != total)) return null
        val result = HashMap<String, String>(rows.length())
        val duplicates = hashSetOf<String>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: if (requireAll) return null else continue
            val id = row.optString("conversationId")
            if (id.isBlank() || result.containsKey(id)) {
                if (requireAll) return null
                duplicates += id
                continue
            }
            val spark = row.optJSONObject("spark")
            result[id] = when {
                spark == null -> "unknown"
                spark.optBoolean("absent") -> "absent"
                else -> spark.optInt("state", -1).toString()
            }
        }
        result.keys.removeAll(duplicates)
        return result
    }
}

internal class StableRows {
    private val recent = ArrayDeque<Map<String, String>>()

    fun observe(read: Fetched) {
        if (recent.size == 3) recent.removeFirst()
        recent.addLast(read.sample(requireAll = false).orEmpty())
    }

    fun verified(full: Fetched): Set<String> {
        if (recent.size < 3) return emptySet()
        return full.sample(requireAll = false).orEmpty().filter { (id, state) ->
            state != "unknown" && recent.all { it[id] == state }
        }.keys
    }
}

internal fun loadConversationsStable(
    budgetMs: Long = CONV_STABLE_BUDGET_MS,
    owner: String = currentRosterOwner().orEmpty(),
    progress: (Int) -> Unit = {},
): Fetched = synchronized(sampling) {
    collectStable(budgetMs, owner, progress)
}

private fun collectStable(budgetMs: Long, owner: String, progress: (Int) -> Unit): Fetched {
    if (owner.isEmpty()) return Fetched(null, "未登录")
    val deadline = android.os.SystemClock.elapsedRealtime() + budgetMs
    var previous: Map<String, String>? = null
    val stableRows = StableRows()
    var repeats = 0
    var reported = -1
    while (true) {
        val read = fetchConversations(owner, light = true)
        val count = read.conversations?.length() ?: 0
        if (count != reported) {
            reported = count
            progress(count)
        }
        if (currentRosterOwner() != owner) return Fetched(null, "账号已变化")
        stableRows.observe(read)
        val sample = read.sample()
        repeats = if (sample == null) 0 else if (sample == previous) repeats + 1 else 1
        previous = sample
        val remaining = deadline - android.os.SystemClock.elapsedRealtime()
        if (repeats >= 3 || remaining <= 0L) {
            val sampledAt = android.os.SystemClock.elapsedRealtime()
            val sampledDay = dayKey()
            val full = fetchConversations(owner, light = false)
            val stable = repeats >= 3 && sample != null && full.sample() == sample
            return full.copy(
                stable = stable,
                stableIds = if (stable) emptySet() else stableRows.verified(full),
                sampledAt = sampledAt,
                sampledDay = sampledDay,
            )
        }
        Thread.sleep(minOf(remaining, CONV_STABLE_SAMPLE_MS))
    }
}

internal fun fetchConversations(owner: String, light: Boolean): Fetched =
    runCatching {
        val json = ImBridge.readConversations(owner, withSpark = true, sampleOnly = light)
        if (json.optBoolean("ok")) {
            Fetched(json.getJSONArray("conversations"), "", json.getInt("total"), owner)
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
