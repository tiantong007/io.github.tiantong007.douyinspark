package com.tiantong.spark.app.relation

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CollectionOutcome(
    val ok: Boolean,
    val message: String,
    val diff: RelationDiff?,
)

object RelationCollector {
    private val DATE = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val STAMP = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    fun collectIfNeeded(
        source: RelationSource?,
        backend: RelationSnapshotBackend,
        force: Boolean = false,
    ): CollectionOutcome? {
        val today = DATE.format(Date())
        if (!force && backend.readAll().any { it.date == today && it.complete }) return null
        return run(source, backend)
    }

    fun run(
        source: RelationSource?,
        backend: RelationSnapshotBackend,
    ): CollectionOutcome {
        source ?: return CollectionOutcome(false, "关系数据源不可用（需完整版）", null)

        val following: RelationFetch
        val followers: RelationFetch
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val fFollowing = pool.submit(java.util.concurrent.Callable { source.fetchFollowing() })
            val fFollowers = pool.submit(java.util.concurrent.Callable { source.fetchFollowers() })
            following = fFollowing.get()
            followers = fFollowers.get()
        } finally {
            pool.shutdown()
        }
        if (!following.complete || !followers.complete) {
            return CollectionOutcome(
                false,
                "取数不完整（关注 ${following.users.size}/${following.total}，" +
                    "粉丝 ${followers.users.size}/${followers.total}），本次不写快照",
                null,
            )
        }

        val today = DATE.format(Date())
        val snapshot = RelationSnapshot(today, true, following.users, followers.users, STAMP.format(Date()))
        val prev = backend.readAll().filter { it.date != today && it.complete }.maxByOrNull { it.date }

        if (!backend.write(snapshot)) {
            return CollectionOutcome(false, "快照写入失败", null)
        }
        val diff = prev?.let { RelationDiffEngine.diff(snapshot, it) }
        return CollectionOutcome(true, "关注 ${following.users.size}、粉丝 ${followers.users.size}", diff)
    }
}
