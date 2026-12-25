package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.features.im.resolver.ImResolver
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ImUserToolBridge {
    private const val CALLBACK_TIMEOUT_SEC = 5L

    private val cache =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, JSONObject>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: Map.Entry<String, JSONObject>): Boolean = size > 128
            },
        )

    @Volatile
    private var fetchMethod: Method? = null

    @Volatile
    private var repoInstance: Any? = null

    fun resolve(uid: String): JSONObject? {
        if (uid.isBlank()) return null
        cache[uid]?.let { return it }

        val method: Method
        val instance: Any?
        synchronized(this) {
            if (fetchMethod == null) {
                val pair = ImResolver.resolveUserFetch() ?: return null
                fetchMethod = pair.first
                repoInstance = pair.second
            }
            method = fetchMethod ?: return null
            instance = repoInstance
        }

        return runCatching {
            val paramType = method.parameterTypes.first()
            val param =
                buildParamViaBuilder(paramType, uid)
                    ?: run {
                        val p = paramType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                        var uidSet = false
                        for (field in Reflect.fieldsOf(paramType).values) {
                            if (!uidSet && field.type == String::class.java) {
                                field.set(p, uid)
                                uidSet = true
                            } else if (field.type.isEnum) {
                                val scene =
                                    field.type.enumConstants
                                        ?.firstOrNull { (it as Enum<*>).name == "CACHE_DB_NET" }
                                if (scene != null) field.set(p, scene)
                            }
                        }
                        p
                    }

            val function1 = HostRuntime.requireClassLoader().loadClass("kotlin.jvm.functions.Function1")
            val latch = CountDownLatch(1)
            val callbackBox = arrayOfNulls<Any>(1)
            val callback =
                Proxy.newProxyInstance(
                    function1.classLoader,
                    arrayOf(function1),
                ) { _, m, args ->
                    if (m.name == "invoke") {
                        callbackBox[0] = args?.firstOrNull { it != null }
                        latch.countDown()
                        Unit
                    } else {
                        null
                    }
                }

            val useInstance = repoInstance != null
            val direct =
                if (useInstance) {
                    method.invoke(repoInstance, param, callback)
                } else {
                    method.invoke(null, param, callback)
                }
            val imUser =
                direct ?: run {
                    if (!latch.await(CALLBACK_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                        ModLog.w("im_user uid=$uid 回调超时")
                        return null
                    }
                    callbackBox[0]
                } ?: return null

            extractUserInfo(imUser, uid)?.also { cache[uid] = it }
        }.onFailure { ModLog.w("im_user uid=$uid 失败: $it") }.getOrNull()
    }

    private fun extractUserInfo(
        imUser: Any,
        uid: String,
    ): JSONObject? {
        val out = JSONObject()
        out.put("uid", uid)
        out.put("nickname", Reflect.getter(imUser, "getNickname") as? String ?: "")
        (Reflect.getter(imUser, "getRemarkName") as? String)?.let { out.put("remarkName", it) }
        (Reflect.getter(imUser, "getSecUid") as? String)?.let { out.put("secUid", it) }

        val avatar =
            Reflect.getter(imUser, "getDisplayAvatar")
                ?: Reflect.getter(imUser, "getAvatarThumb")
        avatar?.let {
            (Reflect.field(it, "urlList") as? List<*>)?.firstOrNull()?.let { url ->
                out.put("avatarUrl", url.toString())
            }
        }
        return out.takeIf { it.optString("nickname").isNotEmpty() || it.optString("remarkName").isNotEmpty() }
    }

    private fun buildParamViaBuilder(
        paramType: Class<*>,
        uid: String,
    ): Any? =
        runCatching {
            val builderType = Class.forName("${paramType.name}\$Builder", false, paramType.classLoader)
            val builder = builderType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            runCatching { builderType.getMethod("setUid", String::class.java).invoke(builder, uid) }
            runCatching { builderType.getMethod("setSource", String::class.java).invoke(builder, "spark") }
            val sceneMethod = builderType.methods.firstOrNull { it.name == "setScene" && it.parameterCount == 1 }
            if (sceneMethod != null) {
                val sceneVal = sceneMethod.parameterTypes[0].enumConstants?.firstOrNull { (it as Enum<*>).name == "CACHE_DB_NET" }
                if (sceneVal != null) runCatching { sceneMethod.invoke(builder, sceneVal) }
            }
            builderType.getMethod("build").invoke(builder)
        }.getOrNull()

}
