package com.tiantong.spark.tools.features.pet.bridge

import android.content.Context
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.host.account.AccountBridge
import org.json.JSONObject

internal class PetApiException(
    val code: Int,
    message: String,
    val logId: String = "",
) : RuntimeException(
    buildString {
        append("精灵接口 code=").append(code)
        if (message.isNotBlank()) append(" message=").append(message)
        if (logId.isNotBlank()) append(" log_id=").append(logId)
    },
)

internal object PetHostNetwork {
    private const val BASE_URL = "https://stark-gate.zijieapi.com"
    private const val ENTER_FROM = ""
    private const val SCM_VERSION = "0.0.0.0"
    private const val APP_CONTEXT_CLASS = "com.bytedance.ies.ugc.appcontext.AppContextManager"
    private const val DEVICE_REGISTER_CLASS = "com.ss.android.deviceregister.DeviceRegisterManager"

    fun postJson(
        context: Context,
        path: String,
        conversationShortId: String,
        body: JSONObject,
    ): JSONObject {
        val query =
            linkedMapOf(
                "conversation_short_id" to conversationShortId,
                "aid" to appId().toString(),
                "device_id" to deviceId(),
                "user_id" to (AccountBridge.getCurrentUserId() ?: "0"),
                "enter_from" to ENTER_FROM,
                "scm_version" to SCM_VERSION,
            )
        val payload =
            JSONObject(body.toString()).apply {
                if (!has("conversation_short_id")) put("conversation_short_id", conversationShortId)
                if (!has("enter_from")) put("enter_from", ENTER_FROM)
                if (!has("scm_version")) put("scm_version", SCM_VERSION)
            }
        val response = PetHostApi.postJson(context, BASE_URL + path, query, payload)
        val text = response.body.trim()
        if (text.isEmpty()) {
            throw PetApiException(-1, "响应体为空")
        }
        return runCatching { JSONObject(text) }.getOrElse {
            throw PetApiException(-1, "响应不是 JSON：${text.take(200)}")
        }
    }

    private fun appId(): Int {
        val loader = HostRuntime.requireClassLoader()
        val holder =
            Class.forName(APP_CONTEXT_CLASS, false, loader).getField("INSTANCE").get(null)
                ?: throw IllegalStateException("宿主 AppContextManager 单例为空")
        val value = holder.javaClass.getMethod("getAppId").invoke(holder) as? Number
        return value?.toInt() ?: throw IllegalStateException("宿主 getAppId 返回为空")
    }

    private fun deviceId(): String {
        val loader = HostRuntime.requireClassLoader()
        val value =
            Class.forName(DEVICE_REGISTER_CLASS, false, loader)
                .getMethod("getDeviceId")
                .invoke(null) as? String
        if (value.isNullOrBlank()) {
            throw IllegalStateException("宿主 DeviceRegisterManager.getDeviceId 返回为空")
        }
        return value
    }
}
