package com.tiantong.spark.tools.features.video.bridge

import com.tiantong.spark.host.aweme.CurrentAwemeBridge
import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.tools.features.account.bridge.ProfileBridge
import com.tiantong.spark.tools.features.video.resolver.VideoResolver
import org.json.JSONObject

object VideoBridge {
    fun getVideoDetailJson(
        awemeId: String,
        withAuthor: Boolean,
    ): String {
        if (awemeId.isBlank()) return JsonOut.err("视频 ID 为空")

        val fetchMethod =
            VideoResolver.resolveDetailMethod()
                ?: return JsonOut.err("视频详情接口未定位（DexKit 未就绪或特征失效）")

        val aweme =
            runCatching { fetchMethod.invoke(null, awemeId, "") }
                .getOrElse { return JsonOut.err("视频详情请求失败: ${it.cause ?: it}") }
                ?: return JsonOut.err("视频不存在或已被删除")

        val json =
            runCatching { CurrentAwemeBridge.summaryOf(aweme) }
                .getOrElse { return JsonOut.err("视频数据解析失败: $it") }

        json.optJSONObject("author")?.let { a ->
            json.put("authorUid", a.optString("uid"))
            json.put("authorSecUid", a.optString("secUid"))
        }
        if (withAuthor) attachAuthor(json)
        return json.toString()
    }

    private fun attachAuthor(json: JSONObject) {
        val secUid = json.optString("authorSecUid").ifEmpty { json.optString("authorUid") }
        if (secUid.isEmpty()) return
        runCatching { ProfileBridge.getUserProfileJson(secUid) }
            .getOrNull()
            ?.let { profileText -> runCatching { json.put("author", JSONObject(profileText)) } }
    }

    fun parseStatistics(stats: Any): JSONObject = parseModelToString(stats)

    private fun parseModelToString(target: Any): JSONObject {
        val json = JSONObject()
        val text = target.toString()
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return json

        for (segment in text.substring(start + 1, end).split(", ")) {
            val eq = segment.indexOf('=')
            if (eq <= 0) continue
            val key = segment.substring(0, eq).trim()
            val raw = segment.substring(eq + 1).trim().removeSurrounding("'")
            if (key.isEmpty() || key.contains('{') || raw.contains('{') || raw == "null") continue
            runCatching {
                raw.toLongOrNull()?.let { json.put(key, it) } ?: json.put(key, raw)
            }
        }
        return json
    }
}
