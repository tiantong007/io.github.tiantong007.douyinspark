package com.tiantong.spark.shell

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import com.tiantong.spark.SparkerEntry

class ModuleMain : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        val modulePackage = runCatching { moduleApplicationInfo.packageName }.getOrNull()
        SparkerEntry.onModuleLoaded(this, param.processName, modulePackage)
        ToolsBridge.onModuleLoaded(this, param.processName)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        SparkerEntry.onPackageReady(this, param.packageName, param.classLoader)
        ToolsBridge.onPackageReady(this, param.classLoader)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        ToolsBridge.stop()
        param.setSavedInstanceState(arrayOf(SparkerEntry.saveState(), ToolsBridge.saveState()))
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        param.oldHookHandles.forEach { it.unhook() }
        val saved: Array<*> = (param.savedInstanceState as? Array<*>) ?: emptyArray<Any?>()
        val sparkSaved = (saved.getOrNull(0) as? Array<*>) ?: emptyArray<Any?>()
        val toolsSaved = (saved.getOrNull(1) as? Array<*>) ?: emptyArray<Any?>()
        SparkerEntry.onHotReloaded(this, sparkSaved, param.processName)
        ToolsBridge.onHotReloaded(this, toolsSaved, param.processName)
    }
}
