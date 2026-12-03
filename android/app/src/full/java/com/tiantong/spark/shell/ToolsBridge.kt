package com.tiantong.spark.shell

import io.github.libxposed.api.XposedModule
import com.tiantong.spark.tools.ToolsEntry

/**
 * B 版（full）：把工具层生命周期转给 [ToolsEntry]。
 */
object ToolsBridge {
    fun onModuleLoaded(module: XposedModule, processName: String) =
        ToolsEntry.onModuleLoaded(module, processName)

    fun onPackageReady(module: XposedModule, classLoader: ClassLoader) =
        ToolsEntry.onPackageReady(module, classLoader)

    fun saveState(): Array<Any?> = ToolsEntry.saveState()

    fun onHotReloaded(module: XposedModule, saved: Array<*>, processName: String) =
        ToolsEntry.onHotReloaded(module, saved, processName)

    fun stop() = ToolsEntry.stop()
}
