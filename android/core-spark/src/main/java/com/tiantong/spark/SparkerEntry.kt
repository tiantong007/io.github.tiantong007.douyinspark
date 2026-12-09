package com.tiantong.spark

import android.app.Activity
import android.app.Application
import android.content.Context
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.host.bridge.installRefreshReceiver
import com.tiantong.spark.host.bridge.scheduleOnAppStart
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.host.bridge.startDayWatcher
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.atomic.AtomicBoolean

object SparkerEntry {

    @Volatile
    private var hostClassLoader: ClassLoader? = null

    @Volatile
    private var appContext: Context? = null

    private val installed = AtomicBoolean(false)
    private val attached = AtomicBoolean(false)

    fun onModuleLoaded(module: XposedInterface, processName: String, modulePackage: String? = null) {
        ModLog.bind(module)
        HostRuntime.module = module
        HostRuntime.processName = processName
        if (!modulePackage.isNullOrBlank()) ModuleIdentity.packageName = modulePackage
        ModLog.i("onModuleLoaded: $processName (module=${ModuleIdentity.packageName})")
    }

    fun onPackageReady(module: XposedInterface, packageName: String, classLoader: ClassLoader) {
        if (HostRuntime.processName != packageName) return
        if (!installed.compareAndSet(false, true)) return

        ModLog.i("onPackageReady: $packageName")

        ConfigContract.install(ModuleIdentity.packageName)
        hostClassLoader = classLoader
        HostRuntime.classLoader = classLoader

        hookApplicationAttach(module)
        hookSettingsPage(module, classLoader)
    }

    fun saveState(): Array<Any?> = arrayOf(appContext, hostClassLoader)

    fun onHotReloaded(module: XposedInterface, saved: Array<*>, processName: String) {
        ModLog.bind(module)
        HostRuntime.module = module

        val context = saved.getOrNull(0) as? Context
        val classLoader = saved.getOrNull(1) as? ClassLoader

        appContext = context
        if (context != null) HostRuntime.context = context
        if (classLoader != null) {
            hostClassLoader = classLoader
            HostRuntime.classLoader = classLoader
            hookSettingsPage(module, classLoader)
        }
        HostRuntime.processName = processName
        ModLog.i("热重载完成")
    }

    private fun hookApplicationAttach(module: XposedInterface) {
        val attach =
            runCatching { Application::class.java.getDeclaredMethod("attach", Context::class.java) }
                .onFailure { ModLog.e("Application.attach 定位失败，跳过", it) }
                .getOrNull() ?: return
        module.hook(attach).intercept { chain ->
            val first = attached.compareAndSet(false, true)
            val raw = chain.getArg(0) as Context
            try {

                chain.proceed()
            } finally {
                if (first) {
                    val context = raw.applicationContext ?: raw
                    appContext = context
                    HostRuntime.context = context
                    val self = ModuleIdentity.packageName
                    val fullPkg = "io.github.tiantong007.douyinpro"
                    if (self == "io.github.tiantong007.douyinspark" && isPackageInstalled(context, fullPkg)) {
                        ModLog.w("检测到抖音Pro($fullPkg)已安装，lite 版让位，本轮不启动续火花任务")
                    } else {
                        runCatching { installRefreshReceiver(context) }
                            .onFailure { ModLog.e("刷新会话广播注册失败", it) }
                        runCatching { scheduleOnAppStart() }
                            .onFailure { ModLog.e("续火花任务安排失败", it) }
                        runCatching { (chain.thisObject as? Application)?.let { startDayWatcher(it) } }
                            .onFailure { ModLog.e("跨天值守挂载失败", it) }
                    }
                }
            }
        }
    }

    private fun isPackageInstalled(context: Context, pkg: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(pkg, 0); true }.getOrDefault(false)

    private fun hookSettingsPage(module: XposedInterface, classLoader: ClassLoader) {
        val onCreate = SettingsInjector.targetCreateMethod(classLoader) ?: return
        module.hook(onCreate).intercept { chain ->
            chain.proceed()
            (chain.thisObject as? Activity)?.let { SettingsInjector.injectEntry(it) }
        }
    }
}
