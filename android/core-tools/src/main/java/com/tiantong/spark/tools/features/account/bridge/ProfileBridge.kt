package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.tools.core.ApiPrefix
import com.tiantong.spark.tools.core.ObjectDump
import com.tiantong.spark.tools.features.account.resolver.AccountResolver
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
        if (uidOrSecUid.isBlank()) return errorJson("参数为空")
        profileCache[uidOrSecUid]?.let { return toJson(it, uidOrSecUid, full) }

        val fetchMethod =
            AccountResolver.resolveProfileFetchMethod()
                ?: return errorJson("资料接口未定位（DexKit 未就绪或特征失效）")

        val url = buildUrl(uidOrSecUid)
        val user =
            runCatching {
                fetchMethod.invoke(null, url, false, "")
            }.getOrElse { return errorJson("资料请求失败: ${it.cause ?: it}") }

        if (user == null) return errorJson("资料请求失败（用户可能不存在）")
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
                ObjectDump.shallow(user)
            }
        json.put("ok", true)
        json.put("queriedId", queriedId)
        return json.toString()
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
