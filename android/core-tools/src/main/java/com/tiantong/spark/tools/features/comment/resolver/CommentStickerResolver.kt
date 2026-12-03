package com.tiantong.spark.tools.features.comment.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

object CommentStickerResolver {

    private const val TRENDING_METHOD = "getTrendingEmojis"

    private const val RESOURCE_DETAIL_METHOD = "getResourcesDetail"

    private const val SET_LIST_ANCHOR = "STORE_RECOMMEND"

    private const val RESOURCES_RESPONSE =
        "com.ss.android.ugc.aweme.emoji.store.model.response.ResourcesListAggregationResponse"

    private const val PLATFORM_ABILITY = "com.im.platform.PlatformAbility"
    private const val NETWORK_ABILITY = "com.aweme.im.platform.basic.INetworkAbility"
    private const val COMMON_CONSTANTS = "com.ss.android.constants.CommonConstants"

    private const val IM_API_SUFFIX = "/aweme/v1/"

    private val apis = ConcurrentHashMap<Class<*>, Any>()

    fun resolveListMethod(): Method? = resolveApiMethod(TRENDING_METHOD)

    fun resolveDetailMethod(): Method? = resolveApiMethod(RESOURCE_DETAIL_METHOD)

    fun resolveSetListMethod(): Method? =
        DexKitSupport.resolveCached("comment_sticker_sets") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(SET_LIST_ANCHOR), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes("java.lang.String")
                        returnType = RESOURCES_RESPONSE
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    private fun resolveApiMethod(name: String): Method? =
        DexKitSupport.resolveCached("comment_sticker_api_$name") { dexKit ->
            dexKit
                .findMethod {
                    matcher { name(name, StringMatchType.Equals) }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    fun api(method: Method): Any? {
        val iface = method.declaringClass
        apis[iface]?.let { return it }
        synchronized(apis) {
            apis[iface]?.let { return it }
            val instance =
                runCatching {
                    val network = ToolHostRuntime.hostClass(PLATFORM_ABILITY).getMethod("getNetwork").invoke(null)
                    val prefix =
                        ToolHostRuntime
                            .hostClass(COMMON_CONSTANTS)
                            .getField("API_URL_PREFIX_SI")
                            .get(null) as String
                    ToolHostRuntime
                        .hostClass(NETWORK_ABILITY)
                        .getMethod(
                            "create",
                            Class::class.java,
                            String::class.java,
                            Boolean::class.javaPrimitiveType,
                        ).invoke(network, iface, prefix + IM_API_SUFFIX, true)
                }.getOrElse {
                    ToolModLog.e("表情接口创建失败", it.cause ?: it)
                    return null
                }
            apis[iface] = instance
            return instance
        }
    }
}
