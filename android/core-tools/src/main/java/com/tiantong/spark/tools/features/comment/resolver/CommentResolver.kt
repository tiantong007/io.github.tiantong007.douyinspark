package com.tiantong.spark.tools.features.comment.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object CommentResolver {
    private const val COMMENT_REPLY_PATH = "/aweme/v1/comment/list/reply/"
    private const val COMMENT_API = "com.ss.android.ugc.aweme.comment.api.CommentRealApi"
    private const val RETROFIT_SERVICE = "com.ss.android.ugc.aweme.services.RetrofitService"
    private const val I_RETROFIT_SERVICE = "com.ss.android.ugc.aweme.framework.services.IRetrofitService"
    private const val I_RETROFIT = "com.ss.android.ugc.aweme.framework.services.IRetrofit"
    private const val COMMON_CONSTANTS = "com.ss.android.constants.CommonConstants"

    private const val PUBLISH_PARAM_COUNT = 69

    @Volatile
    private var api: Any? = null

    fun api(): Any? {
        api?.let { return it }
        synchronized(this) {
            api?.let { return it }
            val instance =
                runCatching {
                    val service = retrofitService()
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
                        .invoke(retrofit, ToolHostRuntime.hostClass(COMMENT_API))
                }.getOrElse {
                    ToolModLog.e("评论接口创建失败", it.cause ?: it)
                    return null
                }
            api = instance
            return instance
        }
    }

    fun resolvePublishMethod(): Method? =
        ToolHostRuntime.hostClass(COMMENT_API).methods.firstOrNull { it.parameterCount == PUBLISH_PARAM_COUNT }

    fun resolveReplyFetcher(): Method? =
        DexKitSupport.resolveCached("comment_reply") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(COMMENT_REPLY_PATH), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes(null, "kotlin.coroutines.Continuation")
                        returnType = "java.lang.Object"
                        usingStrings(listOf("comment_id"), StringMatchType.Equals)
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    private fun retrofitService(): Any {
        val entry =
            ToolHostRuntime.hostClass(RETROFIT_SERVICE).declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    it.parameterCount == 0 &&
                    it.returnType.name == I_RETROFIT_SERVICE
            } ?: throw IllegalStateException("Retrofit 服务入口未找到")
        return entry.invoke(null) ?: throw IllegalStateException("Retrofit 服务为空")
    }
}
