package com.tiantong.spark.tools.features.publish.bridge

import com.tiantong.spark.tools.core.ApiError
import com.tiantong.spark.tools.core.ToolReflect
import org.json.JSONObject
import java.lang.reflect.Method
import java.util.LinkedHashMap

object PublishReplayBridge {

    fun sendJson(
        caller: Method,
        fields: LinkedHashMap<String, String>,
    ): String {
        caller.isAccessible = true
        val target =
            if (java.lang.reflect.Modifier
                    .isStatic(caller.modifiers)
            ) {
                null
            } else {
                caller.declaringClass
                    .getDeclaredConstructor()
                    .apply { isAccessible = true }
                    .newInstance()
            }
        val call = caller.invoke(target, fields) ?: return errorJson("发布调用返回为空")

        val response =
            try {
                ToolReflect.invokeOrThrow(call, "execute")
            } catch (t: Throwable) {
                return serverErrorJson(t)
            }
        val httpCode = (ToolReflect.invoke(response, "code") as? Number)?.toInt()
        val body = ToolReflect.invoke(response, "body") ?: return errorJson("发布无响应体（http=$httpCode）")

        val statusField = ToolReflect.field(body, "status_code")
        if (statusField == null) return errorJson("发布响应缺少 status_code（可能未真正发布）")
        val statusCode = (statusField as? Number)?.toInt() ?: -1
        if (statusCode != 0) {
            val message = ToolReflect.field(body, "status_msg") as? String ?: ""
            return errorJson("发布失败 status_code=$statusCode $message")
        }

        val aweme = ToolReflect.field(body, "aweme")

        val awemeId =
            aweme
                ?.let { holder -> (ToolReflect.getter(holder, "getAid") ?: ToolReflect.field(holder, "aid"))?.toString() }
                ?.takeIf { it.isNotBlank() }
                ?: ""
        if (awemeId.isEmpty()) return errorJson("发布未返回作品 id（status_code=0 但无 aweme）")
        val result =
            JSONObject()
                .put("ok", true)
                .put("aweme_id", awemeId)
        httpCode?.let { result.put("http_code", it) }
        (ToolReflect.field(body, "requestId") as? String)
            ?.takeIf { it.isNotEmpty() }
            ?.let { result.put("request_id", it) }
        return result.toString()
    }

    private fun serverErrorJson(t: Throwable): String = errorJson("发布失败：${ApiError.describe(t)}")

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
