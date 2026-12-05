package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.core.HostRetrofit
import com.tiantong.spark.tools.core.JsonOut
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

object RelationListBridge {
    private const val API = "com.ss.android.ugc.aweme.following.api.FollowerApi"
    private const val FETCH = "fetchFollowingList"

    fun listJson(
        userId: String,
        secUid: String,
        count: Int,
        offset: Int,
        p5: Int = 0,
        p6: Int = 0,
        p7: Int = 0,
        maxTime: Long = 0L,
    ): String {
        if (userId.isEmpty() && secUid.isEmpty()) return JsonOut.err("userId 与 secUid 至少给一个")
        val cls =
            runCatching { HostRuntime.hostClass(API) }.getOrNull()
                ?: return JsonOut.err("关系列表接口未定位（$API）")
        val svc = HostRetrofit.create(cls) ?: return JsonOut.err("宿主 Retrofit 创建失败")
        val method =
            cls.methods.firstOrNull { it.name == FETCH && it.parameterCount == 8 }
                ?: return JsonOut.err("$FETCH 方法未找到")

        val raw =
            runCatching {
                val fut = method.invoke(svc, userId, secUid, maxTime, count, offset, p5, p6, p7)
                (fut as? Future<*>)?.get(30, TimeUnit.SECONDS) ?: fut
            }.getOrElse { return JsonOut.err("调用失败: ${it.cause ?: it}") }

        val itemsList = fieldList(raw, "items")
        val followerList = fieldList(raw, "followerDetailList")
        val newFollowerList = fieldList(raw, "newFollowerList")
        val source =
            when {
                itemsList.isNotEmpty() -> "items" to itemsList
                followerList.isNotEmpty() -> "followerDetailList" to followerList
                newFollowerList.isNotEmpty() -> "newFollowerList" to newFollowerList
                else -> "items" to itemsList
            }

        val users = JSONArray()
        for (u in source.second) {
            if (u == null) continue
            users.put(
                JSONObject()
                    .put("uid", pick(u, "uid"))
                    .put("secUid", pick(u, "secUid", "sec_uid"))
                    .put("nickname", pick(u, "nickname") ?: "")
                    .put("remarkName", pick(u, "remarkName", "remark_name") ?: "")
                    .put("uniqueId", pick(u, "uniqueId", "unique_id"))
                    .put("followStatus", pick(u, "followStatus", "follow_status"))
                    .put("followerStatus", pick(u, "followerStatus", "follower_status")),
            )
        }

        return JSONObject()
            .put("ok", true)
            .put("source", source.first)
            .put("count", users.length())
            .put("itemCount", itemsList.size)
            .put("followerDetailCount", followerList.size)
            .put("newFollowerCount", newFollowerList.size)
            .put("fansCount", pick(raw, "fansCount"))
            .put("realFansCount", pick(raw, "realFansCount"))
            .put("hasMore", pick(raw, "isHasMore", "hasMore"))
            .put("maxTime", pick(raw, "maxTime"))
            .put("users", users)
            .toString()
    }

    private fun fieldList(target: Any, name: String): List<*> =
        (runCatching { Reflect.field(target, name) }.getOrNull() as? List<*>) ?: emptyList<Any?>()

    private fun pick(target: Any, vararg names: String): Any? {
        for (name in names) {
            val value = runCatching { Reflect.field(target, name) }.getOrNull()
            if (value != null) return value
        }
        return null
    }
}
