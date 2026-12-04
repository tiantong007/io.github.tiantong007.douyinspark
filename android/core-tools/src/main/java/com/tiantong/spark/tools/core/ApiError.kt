package com.tiantong.spark.tools.core

import org.json.JSONObject
import com.tiantong.spark.core.Reflect

object ApiError {

    fun code(t: Throwable): String? = Regex("error_code\\s*=\\s*(-?\\d+)").find(t.message ?: "")?.groupValues?.get(1)

    fun message(t: Throwable): String? {
        val direct =
            (Reflect.field(t, "mErrorMsg") as? String)?.takeIf { it.isNotBlank() }
                ?: (Reflect.field(t, "mPrompt") as? String)?.takeIf { it.isNotBlank() }
        if (direct != null) return direct
        val response = Reflect.field(t, "mResponse") ?: return null
        val text = response as? String ?: response.toString()
        return runCatching { JSONObject(text).optString("status_msg") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    fun describe(t: Throwable): String {
        val code = code(t)
        val message = message(t)
        return when {
            code != null && message != null -> "error_code=$code $message"
            code != null -> "error_code=$code"
            message != null -> message
            else -> t.message ?: t.toString()
        }
    }
}
