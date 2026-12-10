package com.tiantong.spark.tools.core

import java.lang.reflect.Modifier
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.HostRuntime

object HostRetrofit {
    @Volatile
    private var cachedRetrofit: Any? = null

    private const val RETROFIT_SERVICE = "com.ss.android.ugc.aweme.services.RetrofitService"
    private const val I_RETROFIT_SERVICE = "com.ss.android.ugc.aweme.framework.services.IRetrofitService"
    private const val I_RETROFIT = "com.ss.android.ugc.aweme.framework.services.IRetrofit"
    private const val COMMON_CONSTANTS = "com.ss.android.constants.CommonConstants"

    fun create(apiClass: Class<*>): Any? =
        runCatching {
            val retrofit =
                cachedRetrofit ?: run {
                    val service = service()
                    val prefix =
                        HostRuntime
                            .hostClass(COMMON_CONSTANTS)
                            .getField("API_URL_PREFIX_SI")
                            .get(null) as String
                    service.javaClass
                        .getMethod("createNewRetrofit", String::class.java)
                        .invoke(service, prefix)
                        .also { cachedRetrofit = it }
                }
            HostRuntime
                .hostClass(I_RETROFIT)
                .methods
                .first { it.name == "create" && it.parameterCount == 1 }
                .invoke(retrofit, apiClass)
        }.getOrElse {
            ModLog.e("宿主 Retrofit 创建失败", it.cause ?: it)
            null
        }

    private fun service(): Any {
        val entry =
            HostRuntime.hostClass(RETROFIT_SERVICE).declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType.name == I_RETROFIT_SERVICE
            } ?: throw IllegalStateException("Retrofit 服务入口未找到")
        return entry.invoke(null) ?: throw IllegalStateException("Retrofit 服务为空")
    }
}
