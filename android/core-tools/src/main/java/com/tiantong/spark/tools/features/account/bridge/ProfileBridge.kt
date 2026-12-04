package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.tools.core.ApiPrefix
import com.tiantong.spark.tools.core.ObjectDump
import com.tiantong.spark.tools.features.account.resolver.AccountResolver
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.LinkedHashMap

object ProfileBridge {
    private const val PROFILE_API_PATH = "/aweme/v1/user/profile/other/"

    private val profileCache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, Any>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: Map.Entry<String, Any>): Boolean = size > 128
            },
        )

    private fun buildUrl(uidOrSecUid: String): String {
        val key = if (uidOrSecUid.all { it.isDigit() }) "user_id" else "sec_user_id"
        return "${ApiPrefix.get()}$PROFILE_API_PATH?$key=$uidOrSecUid"
    }

    fun getUserProfileJson(
        uidOrSecUid: String,
        full: Boolean = false,
    ): String {
        if (uidOrSecUid.isBlank()) return JsonOut.err("参数为空")
        profileCache[uidOrSecUid]?.let { return toJson(it, uidOrSecUid, full) }

        val fetchMethod =
            AccountResolver.resolveProfileFetchMethod()
                ?: return JsonOut.err("资料接口未定位（DexKit 未就绪或特征失效）")

        val url = buildUrl(uidOrSecUid)
        val user =
            runCatching {
                fetchMethod.invoke(null, url, false, "")
            }.getOrElse { return JsonOut.err("资料请求失败: ${it.cause ?: it}") }

        if (user == null) return JsonOut.err("资料请求失败（用户可能不存在）")
        profileCache[uidOrSecUid] = user
        return toJson(user, uidOrSecUid, full)
    }

    private fun toJson(
        user: Any,
        queriedId: String,
        full: Boolean,
    ): String {
        val json =
            if (full) {
                ObjectDump.deep(user)
            } else {
                standardize(ObjectDump.shallow(user)).put("identity_tags", identityTags(user))
            }
        json.put("ok", true)
        json.put("queriedId", queriedId)
        return json.toString()
    }

    private fun standardize(shallow: JSONObject): JSONObject {
        fun str(vararg names: String): String {
            for (n in names) {
                val v = shallow.optString(n)
                if (v.isNotEmpty()) return v
            }
            return ""
        }

        fun num(vararg names: String): Long {
            for (n in names) {
                if (shallow.has(n) && !shallow.isNull(n)) return shallow.optLong(n, 0L)
            }
            return 0L
        }

        val out = JSONObject()
        out.put("uid", str("uid"))
        out.put("sec_uid", str("sec_uid", "secUid"))
        out.put("nickname", str("nickname"))
        out.put("unique_id", str("unique_id", "uniqueId", "shortId"))
        out.put("gender", shallow.optInt("gender", 0))
        out.put("follower_count", num("follower_count", "followerCount"))
        out.put("following_count", num("following_count", "followingCount"))
        out.put("total_favorited", num("total_favorited", "totalFavorited"))
        out.put("aweme_count", num("aweme_count", "awemeCount"))
        out.put("favoriting_count", num("favoriting_count", "favoritingCount"))
        out.put("ip_location", str("ip_location", "ipLocation"))
        out.put("signature", str("signature"))
        for (k in shallow.keys()) {
            if (!out.has(k)) out.put(k, shallow.get(k))
        }
        return out
    }

    private fun identityTags(user: Any): JSONArray {
        val out = JSONArray()
        val list = Reflect.field(user, "identityTagList") as? List<*> ?: return out
        for (item in list) {
            if (item == null) continue
            val name = Reflect.field(item, "b") as? String
            if (!name.isNullOrEmpty()) out.put(name)
        }
        return out
    }

}
