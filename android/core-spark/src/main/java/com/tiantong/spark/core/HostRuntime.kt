package com.tiantong.spark.core

import android.content.Context
import io.github.libxposed.api.XposedInterface

object HostRuntime {
    @Volatile
    var context: Context? = null

    @Volatile
    var classLoader: ClassLoader? = null

    @Volatile
    var processName: String = ""

    @Volatile
    var module: XposedInterface? = null

    @Volatile
    var versionCode: Long = 0L

    fun requireContext(): Context = checkNotNull(context) { "宿主 Context 尚未注入" }

    fun requireClassLoader(): ClassLoader = checkNotNull(classLoader) { "宿主 ClassLoader 尚未注入" }

    fun requireModule(): XposedInterface = checkNotNull(module) { "模块实例尚未绑定" }

    fun hostClass(name: String): Class<*> = Class.forName(name, false, requireClassLoader())
}
