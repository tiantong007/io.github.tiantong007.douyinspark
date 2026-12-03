package com.tiantong.spark.shell

import io.github.libxposed.api.XposedModule

/**
 * A 版（lite）：不带工具层。这里全部是空实现，`:core-tools` 不会被编译进来。
 */
object ToolsBridge {
    fun onModuleLoaded(module: XposedModule, processName: String) = Unit
    fun onPackageReady(module: XposedModule, classLoader: ClassLoader) = Unit
    fun saveState(): Array<Any?> = emptyArray()
    fun onHotReloaded(module: XposedModule, saved: Array<*>, processName: String) = Unit
    fun stop() = Unit
}
