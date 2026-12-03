package com.tiantong.spark.tools.features.publish.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object PublishResolver {
    private const val RETROFIT_CALL = "com.bytedance.retrofit2.Call"
    private const val FORM_MAP = "java.util.LinkedHashMap"

    fun resolvePublishCaller(): Method? =
        DexKitSupport.resolveCached("publish_create_caller") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        paramTypes(FORM_MAP)
                        returnType = RETROFIT_CALL
                    }
                }.firstOrNull { !Modifier.isAbstract(it.modifiers) }
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }
}
