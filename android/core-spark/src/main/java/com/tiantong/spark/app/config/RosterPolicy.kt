package com.tiantong.spark.app.config

import com.tiantong.spark.app.config.model.ConversationSnapshot
import org.json.JSONObject

data class RosterStatus(
    val owner: String = "",
    val raw: Int = 0,
    val read: Int = 0,
    val stable: Boolean = false,
    val complete: Boolean = false,
    val syncedAt: Long = 0L,
    val completeAt: Long = 0L,
    val shrinkKey: String = "",
    val shrinkSince: Long = 0L,
) {
    fun json(): JSONObject = JSONObject()
        .put("owner", owner).put("raw", raw).put("read", read)
        .put("stable", stable).put("complete", complete)
        .put("syncedAt", syncedAt).put("completeAt", completeAt)
        .put("shrinkKey", shrinkKey).put("shrinkSince", shrinkSince)

    companion object {
        fun decode(json: JSONObject?): RosterStatus = if (json == null) RosterStatus() else RosterStatus(
            owner = json.optString("owner"), raw = json.optInt("raw"), read = json.optInt("read"),
            stable = json.optBoolean("stable"), complete = json.optBoolean("complete"),
            syncedAt = json.optLong("syncedAt"), completeAt = json.optLong("completeAt"),
            shrinkKey = json.optString("shrinkKey"), shrinkSince = json.optLong("shrinkSince"),
        )
    }
}

internal object RosterPolicy {
    fun merge(
        config: SparkConfig,
        fresh: List<ConversationSnapshot>,
        now: Long,
        total: Int,
        stable: Boolean,
    ): SparkConfig {
        val rows = fresh.filter { it.conversationId.isNotBlank() }.groupBy { it.conversationId }.values.map { copies ->
            val first = copies.first()
            if (copies.any { it.sparkKnown != first.sparkKnown || it.hasSpark != first.hasSpark || it.state != first.state }) {
                first.copy(sparkKnown = false)
            } else first
        }
        if (rows.isEmpty()) return config
        val old = config.snapshots.associateBy { it.conversationId }
        val seen = rows.mapTo(HashSet()) { it.conversationId }
        val visible = old.values.filterNot { it.isHidden }
        val lost = visible.filter { it.conversationId !in seen }
        val valid = stable && rows.size == total && rows.size == fresh.size
        val largeDrop = lost.isNotEmpty() && lost.size * 5 >= visible.size
        val previous = config.roster
        val key = when {
            !valid -> previous.shrinkKey
            largeDrop -> {
                val ids = lost.map { it.conversationId }.sorted().joinToString("\n")
                java.util.UUID.nameUUIDFromBytes(ids.toByteArray()).toString()
            }
            else -> ""
        }
        val since = when {
            key.isEmpty() -> 0L
            key == previous.shrinkKey -> previous.shrinkSince
            else -> now
        }
        val complete = valid && (!largeDrop || now - since >= SparkConfig.MISS_INTERVAL_MS)
        val status = RosterStatus(
            owner = previous.owner, raw = total, read = rows.size, stable = valid, complete = complete,
            syncedAt = now, completeAt = if (complete) now else previous.completeAt,
            shrinkKey = key, shrinkSince = since,
        )
        val merged = rows.map { item -> observed(item, old[item.conversationId], now, complete) }
        val kept = old.values.mapNotNull { item ->
            if (item.conversationId in seen) return@mapNotNull null
            val missing = item.copy(missing = true)
            if (!complete) return@mapNotNull missing
            if (missing.isHidden && now - missing.updatedAt > SparkConfig.SNAPSHOT_GRACE_MS) {
                return@mapNotNull null
            }
            if (missing.lastMissAt > 0 && now - missing.lastMissAt < SparkConfig.MISS_INTERVAL_MS) {
                return@mapNotNull missing
            }
            missing.copy(
                missCount = missing.missCount + 1,
                firstMissAt = if (missing.firstMissAt == 0L && !missing.isHidden) now else missing.firstMissAt,
                lastMissAt = now,
            )
        }
        return config.copy(snapshots = merged + kept, roster = status)
    }

    private fun observed(
        item: ConversationSnapshot,
        old: ConversationSnapshot?,
        now: Long,
        complete: Boolean,
    ): ConversationSnapshot {
        val candidate = item.copy(
            updatedAt = now, missing = false, missCount = 0, firstMissAt = 0, lastMissAt = 0,
            name = item.name.ifBlank { old?.name.orEmpty() },
            remark = item.remark.ifBlank { old?.remark.orEmpty() },
            avatar = item.avatar.ifBlank { old?.avatar.orEmpty() },
            peerUid = item.peerUid.ifBlank { old?.peerUid.orEmpty() },
        )
        val absent = item.noSparkSince > 0L
        val since = when {
            !absent || !complete -> 0L
            old != null && old.noSparkSince > 0L -> old.noSparkSince
            else -> now
        }
        val alreadyAbsent = old?.confirmed == true && !old.hasSpark
        val known = item.sparkKnown && (!absent || alreadyAbsent ||
            (complete && (old?.hasSpark != true || now - since >= SparkConfig.MISS_INTERVAL_MS)))
        if (known) return candidate.copy(noSparkSince = since)
        if (old == null) return candidate.copy(sparkKnown = false, hasSpark = false, noSparkSince = since)
        return candidate.copy(
            sparkKnown = false, noSparkSince = since, hasSpark = old.hasSpark,
            days = old.days, state = old.state, stateText = old.stateText,
            recoverDays = old.recoverDays, recoverNeedDays = old.recoverNeedDays,
            flameText = old.flameText, expireText = old.expireText, needsRenewal = old.needsRenewal,
        )
    }
}

internal fun SparkConfig.withRoster(saved: SparkConfig, owner: String): SparkConfig = copy(
    roster = saved.roster.copy(owner = owner),
    snapshots = saved.snapshots, conversations = saved.conversations,
    forcedRenew = saved.forcedRenew, forcedSkip = saved.forcedSkip, sentDays = saved.sentDays,
    lastAutoRunAt = saved.lastAutoRunAt, lastAutoDay = saved.lastAutoDay,
    retryRound = saved.retryRound, retryDay = saved.retryDay, retryPending = saved.retryPending,
    petStateJson = saved.petStateJson, petLastResult = saved.petLastResult, petRuns = saved.petRuns,
    petDailyDate = saved.petDailyDate, petDailyResult = saved.petDailyResult,
    hostNote = "", hostNoteAt = 0,
)
