package com.tiantong.spark.tools.core

import org.json.JSONObject

object ApiError {

    fun code(t: Throwable): String? = Regex("error_code\\s*=\\s*(-?\\d+)").find(t.message ?: "")?.groupValues?.get(1)

    fun message(t: Throwable): String? {
        val direct =
            (ToolReflect.field(t, "mErrorMsg") as? String)?.takeIf { it.isNotBlank() }
                ?: (ToolReflect.field(t, "mPrompt") as? String)?.takeIf { it.isNotBlank() }
        if (direct != null) return direct
        val response = ToolReflect.field(t, "mResponse") ?: return null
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
