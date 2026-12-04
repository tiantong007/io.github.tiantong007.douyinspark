package com.tiantong.spark.tools.core

import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.HostRuntime

object DexKitSupport {

    const val FEED_AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"

    @Volatile
    private var bridge: DexKitBridge? = null

    @Volatile
    private var hostApkPath: String? = null

    @Volatile
    private var moduleApkPath: String? = null

    @Volatile
    private var initialized = false

    @Volatile
    private var hostVersionCode: Long = -1

    private val methodCache = java.util.concurrent.ConcurrentHashMap<String, Method>()

    fun init(
        hostApkPath: String,
        moduleApkPath: String,
        hostVersionCode: Long,
    ) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            this.hostApkPath = hostApkPath
            this.moduleApkPath = moduleApkPath
            this.hostVersionCode = hostVersionCode
            initialized = true
        }
        ModLog.i("DexKit：宿主版本=$hostVersionCode, apk=$hostApkPath")
    }

    fun resolveCached(
        feature: String,
        find: (DexKitBridge) -> Method?,
    ): Method? {
        methodCache[feature]?.let { return it }
        if (!initialized) return null

        val context = HostRuntime.context
        val cacheKey = ResolvedCache.versionedKey(hostVersionCode, feature)
        if (context != null) {
            ResolvedCache.load(context, cacheKey)?.let { cached ->
                val parts = cached.split("#", limit = 3)
                val className = parts[0]
                val methodName = parts.getOrNull(1) ?: ""
                val paramTypes = if (parts.size == 3) parts[2] else null
                restoreMethod(HostRuntime.requireClassLoader(), className, methodName, paramTypes)?.let {
                    methodCache[feature] = it
                    if (paramTypes == null) {

                        val upgraded = it.parameterTypes.joinToString(",") { type -> type.name }
                        ResolvedCache.save(context, cacheKey, "${it.declaringClass.name}#${it.name}#$upgraded")
                    }
                    return it
                }
            }
        }

        val dexKit = dexKit() ?: return null
        val method = find(dexKit) ?: return null

        methodCache[feature] = method
        val paramTypes = method.parameterTypes.joinToString(",") { it.name }
        context?.let {
            ResolvedCache.save(it, cacheKey, "${method.declaringClass.name}#${method.name}#$paramTypes")
        }
        return method
    }

    val apkPath: String?
        get() = hostApkPath

    val hostVersion: Long
        get() = hostVersionCode

    fun bridgeIfReady(): DexKitBridge? = bridge

    fun bridgeOrNull(): DexKitBridge? = dexKit()

    private fun dexKit(): DexKitBridge? {
        bridge?.let { return it }
        synchronized(this) {
            bridge?.let { return it }
            val apk = hostApkPath ?: return null
            val moduleApk = moduleApkPath ?: return null
            ModLog.i("DexKit：缓存未命中，开始查询dex")
            loadDexKitLibrary(moduleApk)
            val created =
                runCatching { DexKitBridge.create(apk) }
                    .onFailure { ModLog.e("DexKit：加载dexkit失败", it) }
                    .getOrNull() ?: return null
            created.setMaxConcurrentQueries(0)
            created.setThreadNum(minOf(8, Runtime.getRuntime().availableProcessors()))
            bridge = created
            return created
        }
    }

    private fun loadDexKitLibrary(moduleApkPath: String) {
        runCatching { System.loadLibrary("dexkit") }.onSuccess { return }
        runCatching { System.load("$moduleApkPath!/lib/arm64-v8a/libdexkit.so") }
    }

    private fun restoreMethod(
        classLoader: ClassLoader,
        className: String,
        methodName: String,
        paramTypes: String?,
    ): Method? =
        runCatching {
            val candidates =
                Class
                    .forName(className, false, classLoader)
                    .declaredMethods
                    .filter { it.name == methodName }
            if (paramTypes == null) {

                candidates.singleOrNull()
            } else {
                candidates.firstOrNull { it.parameterTypes.joinToString(",") { type -> type.name } == paramTypes }
            }
        }.getOrNull()
}
