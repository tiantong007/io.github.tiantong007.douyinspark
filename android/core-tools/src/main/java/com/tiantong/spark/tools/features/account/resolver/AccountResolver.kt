package com.tiantong.spark.tools.features.account.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

object AccountResolver {
    private const val ACCOUNT_USER_SERVICE = "com.ss.android.ugc.aweme.account.service.IAccountUserService"
    private const val PROFILE_USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val PROFILE_API_PATH = "/aweme/v1/user/profile/other/"

    fun resolveSwitchMethod(): Method? =
        DexKitSupport.resolveCached("account_switch") { dexKit ->
            dexKit
                .findClass {
                    matcher { addInterface(ACCOUNT_USER_SERVICE) }
                }.findMethod {
                    matcher {
                        paramTypes(PROFILE_USER, "java.lang.String")
                        returnType = "void"
                    }
                }.singleOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    fun resolveProfileFetchMethod(): Method? =
        DexKitSupport.resolveCached("profile_fetch") { dexKit ->
            dexKit
                .findClass {
                    matcher { usingStrings(listOf(PROFILE_API_PATH), StringMatchType.Equals) }
                }.findMethod {
                    matcher {
                        paramTypes("java.lang.String", "boolean", "java.lang.String")
                        returnType = PROFILE_USER
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }
}
