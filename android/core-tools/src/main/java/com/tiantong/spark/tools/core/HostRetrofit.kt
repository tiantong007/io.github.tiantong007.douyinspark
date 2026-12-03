package com.tiantong.spark.tools.core

import java.lang.reflect.Modifier

object HostRetrofit {
    private const val RETROFIT_SERVICE = "com.ss.android.ugc.aweme.services.RetrofitService"
    private const val I_RETROFIT_SERVICE = "com.ss.android.ugc.aweme.framework.services.IRetrofitService"
    private const val I_RETROFIT = "com.ss.android.ugc.aweme.framework.services.IRetrofit"
    private const val COMMON_CONSTANTS = "com.ss.android.constants.CommonConstants"

    fun create(apiClass: Class<*>): Any? =
        runCatching {
            val service = service()
            val prefix =
                ToolHostRuntime
                    .hostClass(COMMON_CONSTANTS)
                    .getField("API_URL_PREFIX_SI")
                    .get(null) as String
            val retrofit =
                service.javaClass
                    .getMethod("createNewRetrofit", String::class.java)
                    .invoke(service, prefix)
            ToolHostRuntime
                .hostClass(I_RETROFIT)
                .methods
                .first { it.name == "create" && it.parameterCount == 1 }
                .invoke(retrofit, apiClass)
        }.getOrElse {
            ToolModLog.e("宿主 Retrofit 创建失败", it.cause ?: it)
            null
        }

    private fun service(): Any {
        val entry =
            ToolHostRuntime.hostClass(RETROFIT_SERVICE).declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType.name == I_RETROFIT_SERVICE
            } ?: throw IllegalStateException("Retrofit 服务入口未找到")
        return entry.invoke(null) ?: throw IllegalStateException("Retrofit 服务为空")
    }
}
