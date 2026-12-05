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

object VisitorListBridge {
    private const val NEW_PATH = "/aweme/v1/visitor/list/new/"
    private const val HISTORY_PATH = "/aweme/v1/visitor/list/history/"
    private const val OBSERVABLE = "io.reactivex.Observable"
    private val NEW_PARAMS =
        arrayOf("java.lang.Long", "java.lang.Integer", "java.lang.Long", "java.lang.Integer", "java.lang.Integer")
    private val HISTORY_PARAMS =
        arrayOf("java.lang.Long", "java.lang.Integer", "java.lang.Long", "java.lang.Integer")

    fun visitorsJson(cursor: Long = 0L, count: Int = 20, history: Boolean = false): String {
        val method = visitorMethod(history) ?: return JsonOut.err("访客列表接口未定位（${if (history) HISTORY_PATH else NEW_PATH}）")
        val svc = HostRetrofit.create(method.declaringClass) ?: return JsonOut.err("宿主 Retrofit 创建失败")

        val raw =
            runCatching {
                val obs =
                    if (history) {
                        method.invoke(svc, cursor, count, 0L, 0)
                    } else {
                        method.invoke(svc, cursor, count, 0L, 0, 0)
                    }
                obs.javaClass.methods
                    .firstOrNull { it.name == "blockingFirst" && it.parameterCount == 0 }
                    ?.invoke(obs)
                    ?: obs
            }.getOrElse { return JsonOut.err("调用失败: ${it.cause ?: it}") }

        val visitors = fieldList(raw, "visitorList")
        return JSONObject()
            .put("ok", true)
            .put("mode", if (history) "history" else "new")
            .put("count", visitors.size)
            .put("hasMore", Reflect.field(raw, "hasMore"))
            .put("nextCursor", Reflect.field(raw, "nextCursor"))
            .put("filterCount", Reflect.field(raw, "filterCount"))
            .put("filterText", Reflect.field(raw, "filterText"))
            .put("visitors", visitorsJson(visitors))
            .toString()
    }

    private fun visitorMethod(history: Boolean): Method? =
        DexKitSupport.resolveCached(if (history) "visitor_history" else "visitor_new") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        paramTypes(*(if (history) HISTORY_PARAMS else NEW_PARAMS))
                        returnType(OBSERVABLE, StringMatchType.Equals)
                    }
                }.singleOrNull()
                ?.getMethodInstance(HostRuntime.requireClassLoader())
        }

    private fun visitorsJson(list: List<*>): JSONArray {
        val out = JSONArray()
        for (u in list) {
            if (u == null) continue
            val o = JSONObject()
            putIf(o, "uid", pick(u, "uid"))
            putIf(o, "secUid", pick(u, "secUid", "sec_uid"))
            putIf(o, "nickname", pick(u, "nickname"))
            putIf(o, "uniqueId", pick(u, "uniqueId", "unique_id"))
            putIf(o, "remarkName", pick(u, "remarkName", "remark_name"))
            putIf(o, "signature", pick(u, "signature"))
            putIf(o, "gender", pick(u, "gender"))
            putIf(o, "followerCount", pick(u, "followerCount"))
            putIf(o, "followingCount", pick(u, "followingCount"))
            putIf(o, "awemeCount", pick(u, "awemeCount"))
            putIf(o, "totalFavorited", pick(u, "totalFavorited"))
            putIf(o, "followStatus", pick(u, "followStatus", "follow_status"))
            putIf(o, "followerStatus", pick(u, "followerStatus", "follower_status"))
            putIf(o, "ipLocation", pick(u, "ipLocation"))
            putIf(o, "avatar", avatarOf(u))
            out.put(o)
        }
        return out
    }

    private fun avatarOf(u: Any): String? {
        val thumb = runCatching { Reflect.field(u, "avatarThumb") }.getOrNull() ?: return null
        return (runCatching { Reflect.field(thumb, "urlList") }.getOrNull() as? List<*>)?.firstOrNull() as? String
    }

    private fun putIf(
        o: JSONObject,
        key: String,
        value: Any?,
    ) {
        if (value != null) o.put(key, value)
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
