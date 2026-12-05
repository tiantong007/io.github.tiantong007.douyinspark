package com.tiantong.spark.tools.features.publish.bridge

import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.tools.core.ApiError
import com.tiantong.spark.core.Reflect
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
        val call = caller.invoke(target, fields) ?: return JsonOut.err("发布调用返回为空")

        val response =
            try {
                Reflect.invokeOrThrow(call, "execute")
            } catch (t: Throwable) {
                return serverErrorJson(t)
            }
        val httpCode = (Reflect.invoke(response, "code") as? Number)?.toInt()
        val body = Reflect.invoke(response, "body") ?: return verifyJson(response, httpCode, "发布无响应体")

        val statusField = Reflect.field(body, "status_code")
        if (statusField == null) return verifyJson(response, httpCode, "发布响应缺少 status_code")
        val statusCode = (statusField as? Number)?.toInt() ?: -1
        if (statusCode != 0) {
            val message = Reflect.field(body, "status_msg") as? String ?: ""
            return JsonOut.err("发布失败 status_code=$statusCode $message")
        }

        val aweme = Reflect.field(body, "aweme")

        val awemeId =
            aweme
                ?.let { holder -> (Reflect.getter(holder, "getAid") ?: Reflect.field(holder, "aid"))?.toString() }
                ?.takeIf { it.isNotBlank() }
                ?: ""
        if (awemeId.isEmpty()) return JsonOut.err("发布未返回作品 id（status_code=0 但无 aweme）")
        val result =
            JSONObject()
                .put("ok", true)
                .put("aweme_id", awemeId)
        httpCode?.let { result.put("http_code", it) }
        (Reflect.field(body, "requestId") as? String)
            ?.takeIf { it.isNotEmpty() }
            ?.let { result.put("request_id", it) }
        return result.toString()
    }

    private fun verifyJson(
        response: Any,
        httpCode: Int?,
        reason: String,
    ): String {
        val decision = headerOf(response, "x-tt-verify-passport-decision")
        val out =
            JSONObject()
                .put("ok", false)
                .put("error", if (decision.isNullOrBlank()) reason else "需要二次验证（$decision）")
        httpCode?.let { out.put("http_code", it) }
        out.put(
            "verify",
            if (decision.isNullOrBlank()) {
                JSONObject().put("required", false)
            } else {
                JSONObject()
                    .put("required", true)
                    .put("decision", decision)
                    .put("manual", true)
            },
        )
        return out.toString()
    }

    private fun headerOf(response: Any, name: String): String? {
        val headers = Reflect.invoke(response, "headers") ?: return null
        return (Reflect.invoke(headers, "get", name) as? String)?.takeIf { it.isNotBlank() }
    }

    private fun serverErrorJson(t: Throwable): String {
        val response = Reflect.invoke(t, "response")
        if (response != null && !headerOf(response, "x-tt-verify-passport-decision").isNullOrBlank()) {
            return verifyJson(response, null, "发布失败：${ApiError.describe(t)}")
        }
        return JsonOut.err("发布失败：${ApiError.describe(t)}")
    }

}
