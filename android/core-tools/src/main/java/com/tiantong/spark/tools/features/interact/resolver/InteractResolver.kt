package com.tiantong.spark.tools.features.interact.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.HostRetrofit
import com.tiantong.spark.core.HostRuntime
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

object InteractResolver {
    private const val DIGG_PATH = "https://aweme.snssdk.com/aweme/v1/commit/item/digg/"
    private const val COLLECT_API = "com.ss.android.ugc.aweme.platform.collect.imp.aweme.AwemeCollectRequester\$IApi"
    private const val COLLECT_METHOD = "collectAwemeByAwemeType"

    @Volatile
    private var collectApi: Any? = null

    fun resolveDiggMethod(): Method? =
        DexKitSupport.resolveCached("interact_digg") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(DIGG_PATH), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes("java.lang.String", "int", "kotlin.coroutines.Continuation")
                        returnType = "java.lang.Object"
                    }
                }.firstOrNull()
                ?.getMethodInstance(HostRuntime.requireClassLoader())
        }

    fun resolveCollectMethod(): Method = HostRuntime.hostClass(COLLECT_API).methods.first { it.name == COLLECT_METHOD }

    fun collectApi(): Any? {
        collectApi?.let { return it }
        synchronized(this) {
            collectApi?.let { return it }
            val instance = HostRetrofit.create(HostRuntime.hostClass(COLLECT_API)) ?: return null
            collectApi = instance
            return instance
        }
    }
}
