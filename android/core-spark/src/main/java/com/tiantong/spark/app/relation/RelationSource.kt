package com.tiantong.spark.app.relation

data class RelationFetch(
    val complete: Boolean,
    val total: Int,
    val users: List<RelationUser>,
    val error: String? = null,
)

interface RelationSource {
    fun fetchFollowing(): RelationFetch

    fun fetchFollowers(): RelationFetch
}

object RelationSourceRegistry {
    @Volatile
    var source: RelationSource? = null

    fun available(): Boolean = source != null
}
