package com.tiantong.spark.tools

import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModule
import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.features.devtool.bridge.ObjectHandles
import com.tiantong.spark.tools.features.devtool.bridge.WatchBridge
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 工具层入口（B 版专用）：把 doumcp 的 MCP 服务接进本模块的统一 Xposed 入口。
 *
 * 由 `:app` 的 ModuleMain 在 full flavor 下调用；lite flavor 不依赖本模块，
 * 对应 ToolsBridge 是空实现。
 *
 * 只做三件事：绑定 Xposed 模块实例/进程名 → 宿主 Application attach 后启动 MCP 服务
 * → 热重载/停用时关停服务与动态 hook。
 */
object ToolsEntry {
    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var hostClassLoader: ClassLoader? = null

    @Volatile
    private var appContext: Context? = null

    private val installed = AtomicBoolean(false)
    private val attached = AtomicBoolean(false)

    @Volatile
    private var executor: ExecutorService = newExecutor()

    private fun newExecutor(): ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable).apply { isDaemon = true }
        }

    private fun post(block: Runnable) {
        val target =
            synchronized(this) {
                if (executor.isShutdown) executor = newExecutor()
                executor
            }
        runCatching { target.execute(block) }
            .onFailure { ToolModLog.e("工具层任务投递失败（线程池可能已关停）", it) }
    }

    /** onModuleLoaded 阶段：绑定日志与宿主运行时。 */
    fun onModuleLoaded(m: XposedModule, processName: String) {
        module = m
        ToolModLog.bind(m)
        ToolHostRuntime.module = m
        ToolHostRuntime.processName = processName
    }

    /** onPackageReady 阶段：安装 Application.attach hook，attach 后启动 MCP 服务。 */
    fun onPackageReady(m: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        module = m
        hostClassLoader = classLoader
        ToolHostRuntime.classLoader = classLoader
        hookApplicationAttach(m)
    }

    fun saveState(): Array<Any?> = arrayOf(appContext, hostClassLoader)

    fun onHotReloaded(m: XposedModule, saved: Array<*>, processName: String) {
        module = m
        ToolModLog.bind(m)
        ToolHostRuntime.module = m
        ToolHostRuntime.processName = processName
        val context = saved.getOrNull(0) as? Context ?: return
        val cl = saved.getOrNull(1) as? ClassLoader ?: return
        hostClassLoader = cl
        ToolHostRuntime.classLoader = cl
        startMcpServer(m, context)
    }

    /** 热重载前/停用：先停 MCP 服务与动态 hook，再停自有线程。 */
    fun stop() {
        runCatching { McpServerHost.stop() }
        runCatching { WatchBridge.stop() }
        runCatching { ObjectHandles.clear() }
        runCatching { executor.shutdownNow() }
        runCatching { executor.awaitTermination(3, TimeUnit.SECONDS) }
    }

    private fun hookApplicationAttach(m: XposedModule) {
        val attach =
            runCatching { Application::class.java.getDeclaredMethod("attach", Context::class.java) }
                .onFailure { ToolModLog.e("工具层：Application.attach 定位失败", it) }
                .getOrNull() ?: return
        m.hook(attach).intercept { chain ->
            if (attached.compareAndSet(false, true)) {
                val raw = chain.getArg(0) as Context
                runCatching { startMcpServer(m, raw.applicationContext ?: raw) }
                    .onFailure {
                        ToolModLog.e("工具层：MCP 启动失败，允许下次 attach 重试", it)
                        attached.set(false)
                    }
            }
            chain.proceed()
        }
    }

    @Suppress("DEPRECATION")
    private fun startMcpServer(m: XposedModule, appContext: Context) {
        this.appContext = appContext
        ToolHostRuntime.context = appContext
        if (!ModulePrefs.isEnabled(appContext)) return

        val apkPath = appContext.packageResourcePath
        val moduleApkPath = m.moduleApplicationInfo.sourceDir
        val versionCode =
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).let {
                if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
            }

        ToolHostRuntime.versionCode = versionCode
        post {
            runCatching { DexKitSupport.init(apkPath, moduleApkPath, versionCode) }
                .onFailure { ToolModLog.e("DexKit 初始化失败", it) }
            runCatching { FeatureWarmup.warmUpIfNeeded() }
                .onFailure { ToolModLog.e("适配预热失败", it) }
        }
        McpServerHost.start(ModulePrefs.getPort(appContext))
    }
}
