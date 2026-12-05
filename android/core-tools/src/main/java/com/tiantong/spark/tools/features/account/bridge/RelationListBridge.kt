package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.HostRetrofit
import com.tiantong.spark.tools.core.JsonOut
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

object RelationListBridge {
    private const val FANS_API = "com.ss.android.ugc.aweme.following.api.FollowerApi"
    private const val FANS_FETCH = "fetchFollowingList"

    private const val FOLLOWING_API = "X.0WA8"
    private const val FOLLOWING_FETCH = "getFollowingList"
    private const val FOLLOWING_PATH = "/aweme/v1/user/following/list/"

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
            runCatching { HostRuntime.hostClass(FANS_API) }.getOrNull()
                ?: return JsonOut.err("粉丝列表接口未定位（$FANS_API）")
        val svc = HostRetrofit.create(cls) ?: return JsonOut.err("宿主 Retrofit 创建失败")
        val method =
            cls.methods.firstOrNull { it.name == FANS_FETCH && it.parameterCount == 8 }
                ?: return JsonOut.err("$FANS_FETCH 方法未找到")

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

        return JSONObject()
            .put("ok", true)
            .put("source", source.first)
            .put("count", source.second.size)
            .put("itemCount", itemsList.size)
            .put("followerDetailCount", followerList.size)
            .put("newFollowerCount", newFollowerList.size)
            .put("fansCount", pick(raw, "fansCount"))
            .put("realFansCount", pick(raw, "realFansCount"))
            .put("hasMore", pick(raw, "isHasMore", "hasMore"))
            .put("maxTime", pick(raw, "maxTime"))
            .put("users", usersJson(source.second))
            .toString()
    }

    fun followingJson(
        userId: String,
        secUid: String,
        count: Int,
        offset: Int,
        maxTime: Long = 0L,
        minTime: Long = 0L,
        sourceType: Int = 0,
        relationFilterType: Int = 0,
        scene: Int = 0,
    ): String {
        if (userId.isEmpty() && secUid.isEmpty()) return JsonOut.err("userId 与 secUid 至少给一个")
        val method = followingMethod() ?: return JsonOut.err("关注列表接口未定位（$FOLLOWING_PATH）")
        val svc = HostRetrofit.create(method.declaringClass) ?: return JsonOut.err("宿主 Retrofit 创建失败")

        val raw =
            runCatching {
                val obs =
                    method.invoke(
                        svc,
                        userId,
                        secUid,
                        maxTime,
                        minTime,
                        count,
                        offset,
                        sourceType,
                        0,
                        0,
                        0,
                        0,
                        relationFilterType,
                        scene,
                    )
                obs.javaClass.methods
                    .firstOrNull { it.name == "blockingFirst" && it.parameterCount == 0 }
                    ?.invoke(obs)
                    ?: obs
            }.getOrElse { return JsonOut.err("调用失败: ${it.cause ?: it}") }

        val items = fieldList(raw, "items")
        return JSONObject()
            .put("ok", true)
            .put("source", "items")
            .put("count", items.size)
            .put("total", pick(raw, "total"))
            .put("hasMore", pick(raw, "hasMore"))
            .put("maxTime", pick(raw, "maxTime"))
            .put("minTime", pick(raw, "minTime"))
            .put("offset", pick(raw, "offset"))
            .put("users", usersJson(items))
            .toString()
    }

    private fun followingMethod(): Method? =
        runCatching {
            HostRuntime
                .hostClass(FOLLOWING_API)
                .methods
                .firstOrNull { it.name == FOLLOWING_FETCH }
        }.getOrNull() ?: DexKitSupport.resolveCached("following_list") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(FOLLOWING_PATH), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes(
                            "java.lang.String",
                            "java.lang.String",
                            "long",
                            "long",
                            "int",
                            "int",
                            "int",
                            "int",
                            "int",
                            "int",
                            "int",
                            "int",
                            "int",
                        )
                        returnType = "io.reactivex.Observable"
                    }
                }.firstOrNull()
                ?.getMethodInstance(HostRuntime.requireClassLoader())
        }

    private fun usersJson(list: List<*>): JSONArray {
        val users = JSONArray()
        for (u in list) {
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
        return users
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
