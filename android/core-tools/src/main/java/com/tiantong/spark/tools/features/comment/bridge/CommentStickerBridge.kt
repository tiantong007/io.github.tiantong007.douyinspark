package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.comment.resolver.CommentStickerResolver
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object CommentStickerBridge {

    private const val SOURCE_COMMENT = "comment"

    private const val TASK = "bolts.Task"

    private const val DEFAULT_COUNT = 30
    private const val MAX_COUNT = 100
    private const val TIMEOUT_MS = 15_000L
    private const val CACHE_TTL_MS = 5 * 60 * 1000L

    @Volatile
    private var cache: List<Any>? = null

    @Volatile
    private var cachedAt = 0L

    fun getStickersJson(
        awemeId: String,
        count: Int,
        keyword: String,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val emojis = fetch(awemeId, count.coerceIn(1, MAX_COUNT)) ?: return errorJson("表情包清单获取失败")

        val array = JSONArray()
        val kw = keyword.trim()
        emojis.forEachIndexed { index, emoji ->
            emoji ?: return@forEachIndexed
            val item = stickerJson(emoji, index)
            if (kw.isNotEmpty() && !item.optString("name").contains(kw, ignoreCase = true)) return@forEachIndexed
            array.put(item)
        }
        return JSONObject()
            .put("ok", true)
            .put("count", array.length())
            .put("stickers", array)
            .toString()
    }

    fun findSticker(
        awemeId: String,
        stickerId: String,
    ): Any? {
        if (stickerId.isBlank()) return null
        StickerCatalog.find(stickerId)?.let { return it }
        fetch(awemeId, MAX_COUNT)
        return StickerCatalog.find(stickerId)
    }

    private fun fetch(
        awemeId: String,
        count: Int,
    ): List<Any>? {
        cache?.takeIf { System.currentTimeMillis() - cachedAt < CACHE_TTL_MS }?.let { return it }

        val method = CommentStickerResolver.resolveListMethod()
        if (method == null) {
            ToolModLog.e("表情包清单：清单方法未定位")
            return null
        }
        val api = CommentStickerResolver.api(method) ?: return null

        val list =
            runCatching {
                val task =
                    method.invoke(api, null, 0, count, SOURCE_COMMENT, awemeId.ifBlank { null })
                        ?: return null
                val taskClass = Class.forName(TASK, false, task.javaClass.classLoader)

                val await =
                    taskClass.methods.firstOrNull {
                        it.parameterCount == 2 &&
                            it.parameterTypes[0] == Long::class.javaPrimitiveType &&
                            it.parameterTypes[1] == TimeUnit::class.java
                    } ?: throw IllegalStateException("等待方法未定位")
                if (await.invoke(task, TIMEOUT_MS, TimeUnit.MILLISECONDS) as? Boolean != true) {
                    ToolModLog.e("表情包清单：请求超时")
                    return null
                }

                extractList(taskClass.getMethod("getResult").invoke(task))
                    ?: return null.also { ToolModLog.e("表情包清单：请求失败") }
            }.getOrElse {
                ToolModLog.e("表情包清单：请求异常", it.cause ?: it)
                return null
            } ?: return null

        StickerCatalog.remember(list)
        cache = list
        cachedAt = System.currentTimeMillis()
        return list
    }

    private fun extractList(response: Any?): List<Any>? {
        val holder = response?.let { ToolReflect.field(it, "trendingEmojis") } ?: return null
        val field =
            ToolReflect.fieldsOf(holder.javaClass).values.firstOrNull {
                List::class.java.isAssignableFrom(it.type)
            } ?: return null
        return runCatching { field.get(holder) as? List<*> }.getOrNull()?.filterNotNull()
    }

    internal fun stickerJson(
        emoji: Any,
        index: Int,
    ): JSONObject {
        val json =
            JSONObject()
                .put("index", index)
                .put("id", ToolReflect.field(emoji, "id")?.toString() ?: "")
        (ToolReflect.field(emoji, "displayName") as? String)
            ?.takeIf { it.isNotEmpty() }
            ?.let { json.put("name", it) }
        (ToolReflect.field(emoji, "width") as? Number)?.toInt()?.let { json.put("width", it) }
        (ToolReflect.field(emoji, "height") as? Number)?.toInt()?.let { json.put("height", it) }
        (ToolReflect.field(emoji, "stickerType") as? Number)?.toInt()?.let { json.put("stickerType", it) }
        mediaUrls(emoji, "animateUrl")?.let { json.put("animateUrls", it) }
        mediaUrls(emoji, "staticUrl")?.let { json.put("staticUrls", it) }
        return json
    }

    private fun mediaUrls(
        emoji: Any,
        field: String,
    ): JSONArray? {
        val media = ToolReflect.field(emoji, field) ?: return null
        val urls = ToolReflect.field(media, "urlList") as? List<*> ?: return null
        val array = JSONArray()
        for (url in urls) {
            val text = url?.toString()
            if (!text.isNullOrEmpty()) array.put(text)
        }
        return array.takeIf { it.length() > 0 }
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
