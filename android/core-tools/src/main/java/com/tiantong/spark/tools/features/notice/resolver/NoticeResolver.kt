package com.tiantong.spark.tools.features.notice.resolver

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

object NoticeResolver {
    private const val OBSERVABLE = "io.reactivex.Observable"
    private const val LISTENABLE_FUTURE = "com.google.common.util.concurrent.ListenableFuture"

    fun resolveMineCommentMethod(): Method? =
        DexKitSupport.resolveCached("notice_mine_comment") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        name("getMineComment", StringMatchType.Equals)
                        returnType(OBSERVABLE, StringMatchType.Equals)
                        paramTypes("long", "int")
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    fun resolveFetchNoticeMethod(): Method? =
        DexKitSupport.resolveCached("notice_fetch") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        name("fetchNotice", StringMatchType.Equals)
                        returnType(LISTENABLE_FUTURE, StringMatchType.Equals)
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    fun resolveApiHolderClass(): Class<*>? = resolveHolderTagMethod()?.declaringClass

    fun resolveGroupMapMethod(): Method? =
        DexKitSupport.resolveCached("notice_group_map") { dexKit ->
            dexKit
                .findClass {
                    matcher {
                        usingStrings(listOf("subtype_comment", "subtype_danmaku"), StringMatchType.Equals)
                    }
                }.findMethod {
                    matcher {
                        paramTypes("int")
                        returnType("int")
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }

    private fun resolveHolderTagMethod(): Method? =
        DexKitSupport.resolveCached("notice_api_holder") { dexKit ->
            dexKit
                .findMethod {
                    matcher {
                        usingStrings(listOf("NoticeApiManager"), StringMatchType.Equals)
                    }
                }.firstOrNull()
                ?.getMethodInstance(ToolHostRuntime.requireClassLoader())
        }
}
