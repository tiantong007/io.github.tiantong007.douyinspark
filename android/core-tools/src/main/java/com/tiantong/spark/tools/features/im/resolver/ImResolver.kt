package com.tiantong.spark.tools.features.im.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object ImResolver {
    private const val IM_USER_REPOSITORY = "com.ss.android.ugc.aweme.im.sdk.core.IMUserRepository"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.service.model.IMUser"

    @Volatile
    private var repoInstance: Any? = null

    fun resolveUserFetch(): Pair<Method, Any?>? =
        DexKitSupport
            .resolveCached("im_user_fetch") { dexKit ->
                dexKit
                    .findClass {
                        matcher { className(IM_USER_REPOSITORY) }
                    }.findMethod {
                        matcher {
                            returnType = IM_USER
                            paramTypes(null, "kotlin.jvm.functions.Function1")
                        }
                    }.firstOrNull()
                    ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
            }?.let { method ->
                if (repoInstance == null) {
                    val repoClass = method.declaringClass
                    val singletonField =
                        repoClass.declaredFields.firstOrNull {
                            Modifier.isStatic(it.modifiers) && it.type == repoClass
                        } ?: return null
                    singletonField.isAccessible = true
                    repoInstance = singletonField.get(null)
                }
                method to repoInstance
            }
}
