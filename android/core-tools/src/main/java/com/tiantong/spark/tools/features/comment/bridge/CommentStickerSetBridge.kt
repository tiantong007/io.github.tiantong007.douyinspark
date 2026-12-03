package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.comment.resolver.CommentStickerResolver
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object CommentStickerSetBridge {

    private const val SCENE_STORE = "STORE"

    private const val RESOURCES = "com.ss.android.ugc.aweme.emoji.emojichoose.model.Resources"

    private const val TIMEOUT_MS = 20_000L

    fun getSetsJson(setId: String): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")
        return if (setId.isBlank()) listSets() else setStickers(setId)
    }

    private fun listSets(): String {
        val method = CommentStickerResolver.resolveSetListMethod() ?: return errorJson("表情集列表入口未定位")
        val response =
            runCatching { method.invoke(null, SCENE_STORE) }
                .getOrElse {
                    ToolModLog.e("表情集列表：请求异常", it.cause ?: it)
                    return errorJson("表情集列表获取失败")
                } ?: return errorJson("表情集列表获取失败")

        val sets = (ToolReflect.field(response, "storeList") as? List<*>)?.filterNotNull() ?: emptyList()
        val array = JSONArray()
        for (set in sets) {
            val item =
                JSONObject()
                    .put("id", ToolReflect.field(set, "id")?.toString() ?: "")
            (ToolReflect.field(set, "displayName") as? String)
                ?.takeIf { it.isNotEmpty() }
                ?.let { item.put("name", it) }
            (ToolReflect.field(set, "description") as? String)
                ?.takeIf { it.isNotEmpty() }
                ?.let { item.put("description", it) }
            (ToolReflect.field(set, "stickerType") as? Number)?.toInt()?.let { item.put("stickerType", it) }
            (ToolReflect.field(set, "stickerList") as? List<*>)
                ?.takeIf { it.isNotEmpty() }
                ?.let { item.put("count", it.size) }
            array.put(item)
        }
        return JSONObject()
            .put("ok", true)
            .put("count", array.length())
            .put("sets", array)
            .toString()
    }

    private fun setStickers(setId: String): String {
        val method = CommentStickerResolver.resolveDetailMethod() ?: return errorJson("表情集明细方法未定位")
        val api = CommentStickerResolver.api(method) ?: return errorJson("表情接口创建失败")

        val future =
            runCatching { method.invoke(api, "[$setId]") }
                .getOrElse {
                    ToolModLog.e("表情集明细：请求异常", it.cause ?: it)
                    return errorJson("表情集明细获取失败")
                } ?: return errorJson("表情集明细获取失败")

        val response =
            runCatching { awaitFuture(future) }
                .getOrElse {
                    ToolModLog.e("表情集明细：请求失败", it.cause ?: it)
                    return errorJson("表情集明细获取失败")
                } ?: return errorJson("表情集明细获取失败")

        val wrapper =
            (ToolReflect.field(response, "resourcesList") as? List<*>)
                ?.firstOrNull()
                ?: return errorJson("表情集不存在: $setId")

        val set = resourcesOf(wrapper) ?: return errorJson("表情集不存在: $setId")
        val emojis = stickersOf(wrapper)
        StickerCatalog.remember(emojis)

        val array = JSONArray()
        emojis.forEachIndexed { index, emoji -> array.put(CommentStickerBridge.stickerJson(emoji, index)) }

        val setJson = JSONObject().put("id", ToolReflect.field(set, "id")?.toString() ?: setId)
        (ToolReflect.field(set, "displayName") as? String)
            ?.takeIf { it.isNotEmpty() }
            ?.let { setJson.put("name", it) }
        return JSONObject()
            .put("ok", true)
            .put("set", setJson)
            .put("count", array.length())
            .put("stickers", array)
            .toString()
    }

    private fun resourcesOf(wrapper: Any): Any? {
        val resourcesClass = Class.forName(RESOURCES, false, wrapper.javaClass.classLoader)
        val getter =
            wrapper.javaClass.methods.firstOrNull {
                it.parameterCount == 0 && it.returnType == resourcesClass
            } ?: return null
        return runCatching { getter.invoke(wrapper) }.getOrNull()
    }

    private fun stickersOf(wrapper: Any): List<Any> {
        val getter =
            wrapper.javaClass.methods.firstOrNull {
                it.parameterCount == 0 && it.returnType == List::class.java
            } ?: return emptyList()
        return runCatching {
            (getter.invoke(wrapper) as? List<*>)?.filterNotNull()
        }.getOrNull() ?: emptyList()
    }

    private fun awaitFuture(future: Any): Any? =
        Class
            .forName("java.util.concurrent.Future", false, future.javaClass.classLoader)
            .getMethod("get", Long::class.javaPrimitiveType, TimeUnit::class.java)
            .invoke(future, TIMEOUT_MS, TimeUnit.MILLISECONDS)

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
