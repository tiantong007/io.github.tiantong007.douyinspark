package com.tiantong.spark.tools.features.video.bridge

import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.ProfileBridge
import com.tiantong.spark.tools.features.video.resolver.VideoResolver
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Modifier

object VideoBridge {
    private const val VIDEO_URL_MODEL = "com.ss.android.ugc.aweme.feed.model.VideoUrlModel"
    private const val URL_MODEL = "com.ss.android.ugc.aweme.base.model.UrlModel"

    fun getVideoDetailJson(
        awemeId: String,
        withAuthor: Boolean,
    ): String {
        if (awemeId.isBlank()) return errorJson("视频 ID 为空")

        val fetchMethod =
            VideoResolver.resolveDetailMethod()
                ?: return errorJson("视频详情接口未定位（DexKit 未就绪或特征失效）")

        val aweme =
            runCatching { fetchMethod.invoke(null, awemeId, "") }
                .getOrElse { return errorJson("视频详情请求失败: ${it.cause ?: it}") }
                ?: return errorJson("视频不存在或已被删除")

        val json =
            runCatching { extract(aweme) }
                .getOrElse { return errorJson("视频数据解析失败: $it") }

        if (withAuthor) attachAuthor(json)
        return json.toString()
    }

    private fun extract(aweme: Any): JSONObject {
        val json = JSONObject()
        json.put("ok", true)
        json.put("awemeId", ToolReflect.getter(aweme, "getAid")?.toString() ?: ToolReflect.field(aweme, "aid")?.toString() ?: "")
        json.put("desc", ToolReflect.field(aweme, "desc")?.toString() ?: "")

        ToolReflect.getter(aweme, "getAuthorUid")?.let { json.put("authorUid", it.toString()) }
        ToolReflect.getter(aweme, "getSecAuthorUid")?.let { json.put("authorSecUid", it.toString()) }

        ToolReflect.getter(aweme, "getStatistics")?.let { stats ->
            json.put("statistics", parseModelToString(stats))
        }

        ToolReflect.getter(aweme, "getVideo")?.let { video ->
            json.put("video", extractVideo(video))
        }

        ToolReflect.field(aweme, "images")?.let { images ->
            val arr = JSONArray()
            for (image in images as? List<*> ?: emptyList<Any>()) {
                image ?: continue

                (ToolReflect.field(image, "urlList") as? List<*>)?.firstOrNull()?.let { arr.put(it.toString()) }
            }
            if (arr.length() > 0) json.put("images", arr)
        }
        return json
    }

    private fun extractVideo(video: Any): JSONObject {
        val playUrls = JSONArray()
        val coverUrls = JSONArray()
        val seenPlay = mutableSetOf<String>()
        val seenCover = mutableSetOf<String>()

        var current: Class<*>? = video.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val typeName = field.type.name
                val isPlay = typeName == VIDEO_URL_MODEL
                val isCover = typeName == URL_MODEL
                if (!isPlay && !isCover) continue

                field.isAccessible = true
                val holder = runCatching { field.get(video) }.getOrNull() ?: continue
                val urls = readUrlList(holder) ?: continue
                val (target, seen) = if (isPlay) playUrls to seenPlay else coverUrls to seenCover
                for (url in urls) {
                    if (url.isNotEmpty() && seen.add(url)) target.put(url)
                }
            }
            current = current.superclass
        }

        val json = JSONObject()
        json.put("playUrls", playUrls)
        json.put("coverUrls", coverUrls)
        return json
    }

    private fun readUrlList(target: Any): List<String>? {
        val value = ToolReflect.field(target, "urlList") as? List<*> ?: return null
        return value
            .mapNotNull { it?.toString() }
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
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
            val raw = segment.substring(eq + 1).trim().trim('\'')
            if (key.isEmpty() || key.contains('{') || raw.contains('{') || raw == "null") continue
            runCatching {
                raw.toLongOrNull()?.let { json.put(key, it) } ?: json.put(key, raw)
            }
        }
        return json
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
