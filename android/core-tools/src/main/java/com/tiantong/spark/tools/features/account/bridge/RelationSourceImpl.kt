package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.app.relation.RelationFetch
import com.tiantong.spark.app.relation.RelationSource
import com.tiantong.spark.app.relation.RelationSourceRegistry
import com.tiantong.spark.app.relation.RelationUser
import org.json.JSONObject

object RelationSourceImpl : RelationSource {
    private const val PAGE = 30
    private const val MAX_PAGES = 80

    fun register() {
        RelationSourceRegistry.source = this
    }

    override fun fetchFollowing(): RelationFetch = fetch(paging = false)

    override fun fetchFollowers(): RelationFetch = fetch(paging = true)

    private fun fetch(paging: Boolean): RelationFetch {
        val uid = runCatching { AccountToolBridge.getCurrentUserId() }.getOrNull()
            ?: return RelationFetch(false, 0, emptyList(), "未取得当前登录用户（账号服务未就绪）")
        val secUid =
            runCatching { JSONObject(ProfileBridge.getUserProfileJson(uid, false)).optString("sec_uid") }
                .getOrDefault("")

        val collected = LinkedHashMap<String, RelationUser>()
        var maxTime = 0L
        var total = -1
        var pages = 0
        var hasMore = true

        while (pages < MAX_PAGES) {
            val json =
                if (paging) {
                    RelationListBridge.listJson(uid, secUid, PAGE, 0, maxTime = maxTime)
                } else {
                    RelationListBridge.followingJson(uid, secUid, PAGE, 0, maxTime = maxTime)
                }
            val obj = runCatching { JSONObject(json) }.getOrNull()
                ?: return RelationFetch(false, 0, collected.values.toList(), "接口返回非 JSON")
            if (!obj.optBoolean("ok")) {
                val err = obj.optString("error").ifBlank { "接口返回 ok=false" }
                return RelationFetch(false, if (total < 0) collected.size else total, collected.values.toList(), err)
            }

            if (total < 0) {
                total =
                    if (paging) {
                        obj.optInt("total", 0).takeIf { it > 0 } ?: obj.optInt("realFansCount", 0)
                    } else {
                        obj.optInt("total", 0)
                    }
            }

            val before = collected.size
            val users = obj.optJSONArray("users")
            if (users != null) {
                for (i in 0 until users.length()) {
                    val u = users.optJSONObject(i) ?: continue
                    val id = u.optString("uid")
                    if (id.isBlank()) continue
                    collected.putIfAbsent(
                        id,
                        RelationUser(
                            uid = id,
                            secUid = u.optString("secUid"),
                            nickname = u.optString("nickname"),
                            uniqueId = u.optString("uniqueId"),
                            followStatus = u.optInt("followStatus"),
                            followerStatus = u.optInt("followerStatus"),
                        ),
                    )
                }
            }

            hasMore = obj.optBoolean("hasMore")
            pages++
            if (!hasMore) break
            val next = obj.optLong("minTime", 0L)
            if (next <= 0L || next == maxTime || collected.size == before) break
            maxTime = next
        }

        val complete = if (total > 0) collected.size >= total else !hasMore
        return RelationFetch(
            complete = complete,
            total = if (total < 0) collected.size else total,
            users = collected.values.toList(),
            error = if (complete) null else "翻页未收敛（${collected.size}/${if (total < 0) '?' else total}）",
        )
    }
}
