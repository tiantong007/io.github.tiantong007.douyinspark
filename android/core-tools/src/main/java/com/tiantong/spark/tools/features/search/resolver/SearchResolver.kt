package com.tiantong.spark.tools.features.search.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object SearchResolver {
    private const val SEARCH_API = "com.ss.android.ugc.aweme.discover.api.SearchApi\$RealApi"
    private const val RETROFIT_CALL = "com.bytedance.retrofit2.Call"

    @Volatile
    private var apiInstance: Any? = null

    fun resolveApiProvider(): Any? {
        apiInstance?.let { return it }
        synchronized(this) {
            apiInstance?.let { return it }
            val apiClass = ToolHostRuntime.hostClass(SEARCH_API)
            val holder =
                apiClass.declaredFields
                    .firstOrNull { Modifier.isStatic(it.modifiers) && it.type != apiClass }
                    ?.apply { isAccessible = true }
                    ?.get(null) ?: return null
            val instance =
                holder.javaClass.declaredFields
                    .firstOrNull { Modifier.isStatic(it.modifiers) && it.type == apiClass }
                    ?.apply { isAccessible = true }
                    ?.get(null) ?: return null
            apiInstance = instance
            return instance
        }
    }

    fun resolveGenericCall(): Method? =
        DexKitSupport.resolveCached("search_call") { dexKit ->
            dexKit
                .findClass {
                    matcher { className(SEARCH_API) }
                }.findMethod {
                    matcher {
                        paramTypes("java.lang.String", "java.util.Map")
                        returnType = RETROFIT_CALL
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }
}
