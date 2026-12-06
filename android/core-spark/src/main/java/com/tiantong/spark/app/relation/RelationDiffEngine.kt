package com.tiantong.spark.app.relation

object RelationDiffEngine {
    fun diff(
        today: RelationSnapshot,
        prev: RelationSnapshot,
    ): RelationDiff =
        RelationDiff(
            date = today.date,
            prevDate = prev.date,
            newFollowing = added(today.following, prev.following),
            lostFollowing = added(prev.following, today.following),
            newFollowers = added(today.followers, prev.followers),
            lostFollowers = added(prev.followers, today.followers),
        )

    private fun added(
        now: List<RelationUser>,
        before: List<RelationUser>,
    ): List<RelationUser> {
        val beforeUids = before.mapTo(HashSet()) { it.uid }
        return now.filter { it.uid.isNotBlank() && it.uid !in beforeUids }
    }
}
