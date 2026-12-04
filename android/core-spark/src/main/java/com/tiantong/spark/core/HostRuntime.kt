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

    fun requireContext(): Context = context ?: throw IllegalStateException("宿主上下文未捕获")

    fun requireClassLoader(): ClassLoader = classLoader ?: throw IllegalStateException("宿主 ClassLoader 未捕获")

    fun requireModule(): XposedInterface = module ?: throw IllegalStateException("Xposed 模块实例未绑定")

    fun hostClass(name: String): Class<*> = Class.forName(name, false, requireClassLoader())
}
