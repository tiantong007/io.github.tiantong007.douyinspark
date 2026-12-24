package com.tiantong.spark.app.relation

data class RelationUser(
    val uid: String,
    val secUid: String = "",
    val nickname: String = "",
    val uniqueId: String = "",
    val followStatus: Int = 0,
    val followerStatus: Int = 0,
)

data class RelationSnapshot(
    val date: String,
    val complete: Boolean,
    val following: List<RelationUser>,
    val followers: List<RelationUser>,
    val collectedAt: String = "",
) {
    fun sortKey(): String = "$date $collectedAt"
}

data class RelationDiff(
    val date: String,
    val prevDate: String,
    val newFollowing: List<RelationUser>,
    val lostFollowing: List<RelationUser>,
    val newFollowers: List<RelationUser>,
    val lostFollowers: List<RelationUser>,
) {
    val isEmpty: Boolean
        get() = newFollowing.isEmpty() && lostFollowing.isEmpty() &&
            newFollowers.isEmpty() && lostFollowers.isEmpty()
}
