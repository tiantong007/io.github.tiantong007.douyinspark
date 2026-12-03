package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject

object ImEmojiBridge {
    private const val EMOJI_HELPER = "com.ss.android.ugc.aweme.emoji.smallemoji.utils.EmojiResHelper"

    fun getEmojisJson(
        keyword: String?,
        includeHidden: Boolean,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        return runCatching {
            val helperClass = Class.forName(EMOJI_HELPER, false, ToolHostRuntime.requireClassLoader())
            val companion = helperClass.getDeclaredField("Companion").get(null)
            val helper =
                companion.javaClass.methods
                    .firstOrNull { it.parameterCount == 0 && it.returnType == helperClass }
                    ?.invoke(companion)
                    ?: return errorJson("表情资源助手获取失败（IM 未初始化）")

            val count =
                runCatching {
                    (
                        helperClass.methods
                            .first { it.name == "getAllEmojiCount" && it.parameterCount == 0 }
                            .invoke(helper) as Number
                    ).toInt()
                }.getOrDefault(0)
            if (count <= 0) return errorJson("表情目录为空")

            val load =
                helperClass.methods.firstOrNull {
                    it.name == "loadBaseEmoji" && it.parameterCount == 2
                } ?: return errorJson("表情加载方法未找到")

            @Suppress("UNCHECKED_CAST")
            val all =
                load.invoke(helper, 0, count) as? List<*>
                    ?: return errorJson("表情目录读取失败")

            val kw = keyword?.trim()?.removeSurrounding("[", "]") ?: ""

            fun textOf(e: Any): String = runCatching { ToolReflect.getter(e, "getText")?.toString() ?: "" }.getOrDefault("")

            val emojis = JSONArray()
            for (e in all) {
                e ?: continue
                val text = textOf(e)
                if (text.isEmpty()) continue
                val name = text.removeSurrounding("[", "]")
                if (kw.isNotEmpty() &&
                    !name.contains(kw, ignoreCase = true) &&
                    !text.contains(kw, ignoreCase = true)
                ) {
                    continue
                }
                emojis.put(emojiJson(text))
            }

            val out =
                JSONObject()
                    .put("ok", true)
                    .put("count", emojis.length())
                    .put("emojis", emojis)

            if (includeHidden) {
                val limitedList =
                    helperClass.methods
                        .singleOrNull { it.parameterCount == 0 && it.returnType == List::class.java }
                        ?.invoke(helper) as? List<*>
                if (limitedList != null) {
                    val limited = JSONArray()
                    for (e in limitedList) {
                        e ?: continue
                        val text = textOf(e)
                        if (text.isEmpty()) continue
                        val name = text.removeSurrounding("[", "]")
                        if (kw.isNotEmpty() &&
                            !name.contains(kw, ignoreCase = true) &&
                            !text.contains(kw, ignoreCase = true)
                        ) {
                            continue
                        }
                        limited.put(emojiJson(text))
                    }
                    out.put("limitedCount", limited.length())
                    out.put("limited", limited)
                }
            }
            out.toString()
        }.getOrElse {
            ToolModLog.e("getEmojis 失败", it)
            errorJson("表情目录读取异常: ${it.cause ?: it}")
        }
    }

    private fun emojiJson(text: String): JSONObject =
        JSONObject()
            .put("text", text)
            .put("name", text.removeSurrounding("[", "]"))

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
