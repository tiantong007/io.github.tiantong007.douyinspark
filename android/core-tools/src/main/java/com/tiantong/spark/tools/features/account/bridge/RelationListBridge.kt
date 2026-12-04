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
    ): String {
        if (userId.isEmpty() && secUid.isEmpty()) return JsonOut.err("userId 与 secUid 至少给一个")
        val cls =
            runCatching { HostRuntime.hostClass(API) }.getOrNull()
                ?: return JsonOut.err("关注列表接口未定位（$API）")
        val svc = HostRetrofit.create(cls) ?: return JsonOut.err("宿主 Retrofit 创建失败")
        val method =
            cls.methods.firstOrNull { it.name == FETCH && it.parameterCount == 8 }
                ?: return JsonOut.err("$FETCH 方法未找到")

        val raw =
            runCatching {
                val fut = method.invoke(svc, userId, secUid, 0L, count, offset, 0, 0, 0)
                (fut as? Future<*>)?.get(30, TimeUnit.SECONDS) ?: fut
            }.getOrElse { return JsonOut.err("调用失败: ${it.cause ?: it}") }

        val items = pick(raw, "items") as? List<*> ?: emptyList<Any?>()
        val users = JSONArray()
        for (u in items) {
            if (u == null) continue
            users.put(
                JSONObject()
                    .put("uid", pick(u, "uid"))
                    .put("secUid", pick(u, "secUid", "sec_uid"))
                    .put("nickname", pick(u, "nickname"))
                    .put("uniqueId", pick(u, "uniqueId", "unique_id"))
                    .put("followStatus", pick(u, "followStatus", "follow_status"))
                    .put("followerStatus", pick(u, "followerStatus", "follower_status")),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("count", users.length())
            .put("hasMore", pick(raw, "isHasMore", "hasMore"))
            .put("maxTime", pick(raw, "maxTime"))
            .put("users", users)
            .toString()
    }

    private fun pick(target: Any, vararg names: String): Any? {
        for (name in names) {
            val value = runCatching { Reflect.field(target, name) }.getOrNull()
            if (value != null) return value
        }
        return null
    }
}
