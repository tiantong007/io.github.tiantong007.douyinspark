package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.host.im.ImUserRequestFactory
import com.tiantong.spark.tools.features.im.resolver.ImResolver
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Modifier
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

    @Volatile
    private var requestType: Class<*>? = null

    @Volatile
    private var builderType: Class<*>? = null

    @Volatile
    private var sceneField: java.lang.reflect.Field? = null

    private val avatarGetters =
        arrayOf("getDisplayAvatar", "getAvatarThumb", "getAvatar", "getAvatarPreview", "getLocalAvatar")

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
                val type = pair.first.parameterTypes.first()
                requestType = type
                builderType = ImUserRequestFactory.builderType(type, HostRuntime.requireClassLoader())
                sceneField = ImUserRequestFactory.sceneField(type)
            }
            method = fetchMethod ?: return null
            instance = repoInstance
        }

        return runCatching {
            val type = requestType ?: method.parameterTypes.first()
            val params =
                buildList {
                    ImUserRequestFactory.buildWithBuilder(type, builderType, uid)?.let { add(it) }
                    for (field in ImUserRequestFactory.uidFields(type)) {
                        ImUserRequestFactory.buildLegacy(type, field, sceneField, uid)?.let { add(it) }
                    }
                }
            for (param in params) {
                val imUser = fetch(method, instance, param) ?: continue
                val info = extractUserInfo(imUser, uid) ?: continue
                cache[uid] = info
                return@runCatching info
            }
            null
        }.onFailure { ModLog.w("im_user uid=$uid 失败: $it") }.getOrNull()
    }

    private fun fetch(
        method: Method,
        instance: Any?,
        param: Any,
    ): Any? {
        val target = if (Modifier.isStatic(method.modifiers)) null else instance ?: return null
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
        method.invoke(target, param, callback)?.let { return it }
        if (!latch.await(CALLBACK_TIMEOUT_SEC, TimeUnit.SECONDS)) {
            ModLog.w("im_user 回调超时")
            return null
        }
        return callbackBox[0]
    }

    private fun extractUserInfo(
        imUser: Any,
        uid: String,
    ): JSONObject? {
        val gotUid = Reflect.getter(imUser, "getUid") as? String
        if (!gotUid.isNullOrBlank() && gotUid != uid) return null
        val out = JSONObject()
        out.put("uid", uid)
        out.put("nickname", Reflect.getter(imUser, "getNickname") as? String ?: "")
        (Reflect.getter(imUser, "getRemarkName") as? String)?.let { out.put("remarkName", it) }
        (Reflect.getter(imUser, "getSecUid") as? String)?.let { out.put("secUid", it) }

        for (name in avatarGetters) {
            val avatar = Reflect.getter(imUser, name) ?: continue
            val url =
                if (avatar is String) {
                    avatar
                } else {
                    (Reflect.field(avatar, "urlList") as? List<*>)?.firstOrNull()?.toString()
                        ?: (Reflect.getter(avatar, "getUrlList") as? List<*>)?.firstOrNull()?.toString()
                }
            if (!url.isNullOrBlank()) {
                out.put("avatarUrl", url)
                break
            }
        }
        return out.takeIf {
            it.optString("nickname").isNotEmpty() ||
                it.optString("remarkName").isNotEmpty() ||
                it.optString("avatarUrl").isNotEmpty()
        }
    }
}
