package com.tiantong.spark.app.relation

import com.tiantong.spark.core.TimeFmt

data class CollectionOutcome(
    val ok: Boolean,
    val message: String,
    val diff: RelationDiff?,
)

object RelationCollector {
    fun collectIfNeeded(
        source: RelationSource?,
        backend: ProviderRelationBackend,
        force: Boolean = false,
    ): CollectionOutcome? {
        val today = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)
        val all = backend.readAll()
        if (!force && all.any { it.date == today && it.complete }) return null
        return run(source, backend, all)
    }

    fun run(
        source: RelationSource?,
        backend: ProviderRelationBackend,
        existing: List<RelationSnapshot>? = null,
    ): CollectionOutcome {
        source ?: return CollectionOutcome(false, "关系数据源不可用（需完整版）", null)

        val following: RelationFetch
        val followers: RelationFetch
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val fFollowing = pool.submit(java.util.concurrent.Callable { source.fetchFollowing() })
            val fFollowers = pool.submit(java.util.concurrent.Callable { source.fetchFollowers() })
            try {
                following = fFollowing.get(30, java.util.concurrent.TimeUnit.SECONDS)
                followers = fFollowers.get(30, java.util.concurrent.TimeUnit.SECONDS)
            } catch (e: java.util.concurrent.TimeoutException) {
                fFollowing.cancel(true)
                fFollowers.cancel(true)
                return CollectionOutcome(false, "取数超时", null)
            }
        } finally {
            pool.shutdownNow()
        }
        if (!following.complete || !followers.complete) {
            return CollectionOutcome(
                false,
                "取数不完整（关注 ${following.users.size}/${following.total}，" +
                    "粉丝 ${followers.users.size}/${followers.total}），本次不写快照",
                null,
            )
        }

        val today = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)
        val snapshot = RelationSnapshot(today, true, following.users, followers.users, TimeFmt.fmt("yyyy-MM-dd HH:mm:ss", locale = java.util.Locale.US))
        val curKey = snapshot.sortKey()
        val prev = (existing ?: backend.readAll()).filter { it.complete && it.sortKey() < curKey }.maxByOrNull { it.sortKey() }

        if (!backend.write(snapshot)) {
            return CollectionOutcome(false, "快照写入失败", null)
        }
        val diff = prev?.let { RelationDiffEngine.diff(snapshot, it) }
        return CollectionOutcome(true, "关注 ${following.users.size}、粉丝 ${followers.users.size}", diff)
    }
}
