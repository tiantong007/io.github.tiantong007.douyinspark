package com.tiantong.spark.tools.features.video.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

object VideoResolver {
    private const val VIDEO_DETAIL_PATH = "/aweme/v1/aweme/detail/"
    private const val LISTENABLE_FUTURE = "com.google.common.util.concurrent.ListenableFuture"

    fun resolveDetailMethod(): Method? =
        DexKitSupport.resolveCached("video_detail") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(VIDEO_DETAIL_PATH), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        returnType = DexKitSupport.FEED_AWEME
                        paramTypes("java.lang.String", "java.lang.String")
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    fun resolveDeleteMethod(): Method? =
        DexKitSupport.resolveCached("video_delete") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        name("deleteItem", StringMatchType.Equals)
                        returnType(LISTENABLE_FUTURE, StringMatchType.Equals)
                        paramTypes("java.lang.String", "java.lang.Integer")
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }
}
