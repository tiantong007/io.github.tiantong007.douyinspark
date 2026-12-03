package com.tiantong.spark.tools.features.video.bridge

import com.tiantong.spark.tools.core.ApiPrefix
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.video.resolver.VideoResolver
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.Future

object VideoDeleteBridge {
    private const val RETROFIT_SERVICE = "com.ss.android.ugc.aweme.services.RetrofitService"
    private const val I_RETROFIT_SERVICE = "com.ss.android.ugc.aweme.framework.services.IRetrofitService"
    private const val I_RETROFIT = "com.ss.android.ugc.aweme.framework.services.IRetrofit"

    private const val IS_SOFT_DELETE = 0

    fun deleteAwemesJson(awemeIds: List<String>): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录，无法删除作品")
        if (awemeIds.isEmpty()) return errorJson("awemeIds 不能为空")

        val method = VideoResolver.resolveDeleteMethod() ?: return errorJson("作品删除接口未定位")
        val api =
            runCatching { createApi(method.declaringClass) }
                .getOrElse { return errorJson("作品删除接口创建失败: ${it.cause ?: it}") }
                ?: return errorJson("作品删除接口创建失败")

        val results = JSONArray()
        for (awemeId in awemeIds) {
            results.put(deleteOne(method, api, awemeId))
        }
        return JSONObject().put("ok", true).put("results", results).toString()
    }

    private fun deleteOne(
        method: Method,
        api: Any,
        awemeId: String,
    ): JSONObject {
        val item = JSONObject().put("id", awemeId)
        return runCatching {
            val future =
                method.invoke(api, awemeId, IS_SOFT_DELETE)
                    ?: return@runCatching item.put("ok", false).put("error", "接口返回为空")
            val response = (future as Future<*>).get()
            val code = (ToolReflect.field(response, "status_code") as? Number)?.toInt() ?: 0
            if (code != 0) {
                item.put("ok", false).put("error", ToolReflect.field(response, "status_msg") as? String ?: "status_code=$code")
            } else {
                item.put("ok", true)
            }
        }.getOrElse { item.put("ok", false).put("error", (it.cause ?: it).toString()) }
    }

    private fun createApi(apiClass: Class<*>): Any? {
        val service =
            ToolHostRuntime
                .hostClass(RETROFIT_SERVICE)
                .declaredMethods
                .firstOrNull {
                    Modifier.isStatic(it.modifiers) &&
                        it.parameterCount == 0 &&
                        it.returnType.name == I_RETROFIT_SERVICE
                }?.invoke(null)
                ?: return null
        val retrofit =
            service.javaClass
                .getMethod("createNewRetrofit", String::class.java)
                .invoke(service, ApiPrefix.get())
        return ToolHostRuntime
            .hostClass(I_RETROFIT)
            .methods
            .first { it.name == "create" && it.parameterCount == 1 }
            .invoke(retrofit, apiClass)
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
