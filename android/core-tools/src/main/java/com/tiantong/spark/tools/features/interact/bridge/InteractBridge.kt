package com.tiantong.spark.tools.features.interact.bridge

import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.tools.core.SuspendInvoker
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.interact.resolver.InteractResolver
import com.tiantong.spark.tools.features.video.resolver.VideoResolver
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException

object InteractBridge {
    private const val DIGG_LIKE = 0
    private const val DIGG_CANCEL = 1
    private val DIGG_STATE = Regex("\"is_digg\"\\s*:\\s*(\\d)")
    private const val COLLECT_ADD = 1
    private const val COLLECT_REMOVE = 0

    private const val ENTER_FROM = "homepage_hot"

    fun diggAwemeJson(
        awemeId: String,
        like: Boolean,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录，无法点赞")
        val method = InteractResolver.resolveDiggMethod() ?: return JsonOut.err("点赞方法定位失败（需更新特征）")
        val alreadyDigged = if (like) resolveAlreadyDigged(awemeId) else false
        return try {
            val raw = SuspendInvoker.invoke(method, null, listOf(awemeId, if (like) DIGG_LIKE else DIGG_CANCEL))
            val rawText = raw?.toString().orEmpty()
            val state = DIGG_STATE.find(rawText)?.groupValues?.get(1)?.toIntOrNull()
            if (state != null && (state == 1) != like) {
                return JsonOut.err("点赞未生效：服务端 is_digg=$state，期望 ${if (like) 1 else 0}")
            }
            val already: Any = state?.let { it == 1 } ?: alreadyDigged ?: JSONObject.NULL
            JSONObject()
                .put("ok", true)
                .put("awemeId", awemeId)
                .put("digg", like)
                .put("alreadyDigged", already)
                .put("raw", describe(raw))
                .toString()
        } catch (t: Throwable) {
            JsonOut.err("点赞失败: ${causeOf(t)}")
        }
    }

    private fun describe(v: Any?): String {
        if (v == null) return "null"
        val text = runCatching { v.toString() }.getOrNull() ?: "<toString 抛异常>"
        return v.javaClass.name + " :: " + text.take(800)
    }

    fun collectAwemeJson(
        awemeId: String,
        collect: Boolean,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录，无法收藏")
        val detail = resolveAwemeDetail(awemeId) ?: return JsonOut.err("作品详情获取失败")
        val api = InteractResolver.collectApi() ?: return JsonOut.err("收藏接口创建失败")
        val method = InteractResolver.resolveCollectMethod()
        return try {
            val single =
                method.invoke(
                    api,
                    awemeId,
                    detail.awemeType,
                    if (collect) COLLECT_ADD else COLLECT_REMOVE,
                    true,
                    false,
                    0,
                    null,
                    0,
                    null,
                    false,
                    ENTER_FROM,
                    detail.authorUid,
                    0,
                    0L,
                    0L,
                    0L,
                    null,
                    null,
                    0,
                    null,
                    null,
                    null,
                )
            awaitSingle(single)
            JSONObject()
                .put("ok", true)
                .put("awemeId", awemeId)
                .put("collect", collect)
                .toString()
        } catch (t: Throwable) {
            JsonOut.err("收藏失败: ${causeOf(t)}")
        }
    }

    private fun resolveAwemeDetail(awemeId: String): AwemeDetail? {
        val method = VideoResolver.resolveDetailMethod() ?: return null
        val aweme = runCatching { method.invoke(null, awemeId, "") }.getOrNull() ?: return null
        val awemeType =
            runCatching { aweme.javaClass.getMethod("getAwemeType").invoke(aweme) as Int }.getOrNull()
                ?: return null
        val authorUid = runCatching { aweme.javaClass.getMethod("getAuthorUid").invoke(aweme) as? String }.getOrNull()
        val userDigged =
            runCatching {
                val m =
                    aweme.javaClass.methods.firstOrNull {
                        it.name == "getUserDigg" || it.name == "isUserDigg" ||
                            it.name == "getUserDigged" || it.name == "isUserDigged"
                    }
                m?.invoke(aweme)
            }.getOrNull()
        return AwemeDetail(awemeType, authorUid, userDigged)
    }

    private data class AwemeDetail(
        val awemeType: Int,
        val authorUid: String?,
        val userDigged: Any? = null,
    )

    private fun resolveAlreadyDigged(awemeId: String): Boolean? {
        val detail = resolveAwemeDetail(awemeId) ?: return null
        return when (val v = detail.userDigged) {
            is Boolean -> v
            is Number -> if (v.toInt() == 0) null else true
            else -> null
        }
    }

    private fun awaitSingle(single: Any): Any? {
        val latch = java.util.concurrent.CountDownLatch(1)
        val result = arrayOfNulls<Any>(1)
        val failure = arrayOfNulls<Throwable>(1)
        val observerClass = Class.forName("io.reactivex.SingleObserver", false, single.javaClass.classLoader)
        val observer =
            java.lang.reflect.Proxy.newProxyInstance(observerClass.classLoader, arrayOf(observerClass)) { _, m, a ->
                when (m.name) {
                    "onSuccess" -> {
                        result[0] = a?.firstOrNull()
                        latch.countDown()
                    }

                    "onError" -> {
                        failure[0] = a?.firstOrNull() as? Throwable
                        latch.countDown()
                    }

                    else -> {
                        Unit
                    }
                }
                null
            }
        val subscribe =
            single.javaClass.methods.firstOrNull {
                it.parameterCount == 1 && it.parameterTypes[0].name == "io.reactivex.SingleObserver"
            } ?: throw IllegalStateException("Single 订阅方法未找到")
        subscribe.invoke(single, observer)
        if (!latch.await(30, java.util.concurrent.TimeUnit.SECONDS)) {
            throw IllegalStateException("收藏请求超时")
        }
        failure[0]?.let { throw it }
        return result[0]
    }

    private fun causeOf(t: Throwable): Throwable = (t as? InvocationTargetException)?.targetException ?: t

}
