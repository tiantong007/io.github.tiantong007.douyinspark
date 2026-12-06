package com.tiantong.spark.tools

import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModule
import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.relation.ProviderRelationBackend
import com.tiantong.spark.app.relation.RelationCollector
import com.tiantong.spark.app.relation.RelationSourceRegistry
import com.tiantong.spark.tools.features.account.bridge.RelationSourceImpl
import com.tiantong.spark.tools.features.devtool.bridge.ObjectHandles
import com.tiantong.spark.tools.features.devtool.bridge.WatchBridge
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
            .onFailure { ModLog.e("工具层任务投递失败（线程池可能已关停）", it) }
    }

    fun onModuleLoaded(m: XposedModule, processName: String) {
        module = m
        ModLog.bind(m)
        HostRuntime.module = m
        HostRuntime.processName = processName
    }

    fun onPackageReady(m: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        module = m
        hostClassLoader = classLoader
        HostRuntime.classLoader = classLoader
        hookApplicationAttach(m)
    }

    fun saveState(): Array<Any?> = arrayOf(appContext, hostClassLoader)

    fun onHotReloaded(m: XposedModule, saved: Array<*>, processName: String) {
        module = m
        ModLog.bind(m)
        HostRuntime.module = m
        HostRuntime.processName = processName
        val context = saved.getOrNull(0) as? Context ?: return
        val cl = saved.getOrNull(1) as? ClassLoader ?: return
        hostClassLoader = cl
        HostRuntime.classLoader = cl
        startMcpServer(m, context)
    }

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
                .onFailure { ModLog.e("工具层：Application.attach 定位失败", it) }
                .getOrNull() ?: return
        m.hook(attach).intercept { chain ->
            if (attached.compareAndSet(false, true)) {
                val raw = chain.getArg(0) as Context
                runCatching { startMcpServer(m, raw.applicationContext ?: raw) }
                    .onFailure {
                        ModLog.e("工具层：MCP 启动失败，允许下次 attach 重试", it)
                        attached.set(false)
                    }
            }
            chain.proceed()
        }
    }

    @Suppress("DEPRECATION")
    private fun startMcpServer(m: XposedModule, appContext: Context) {
        this.appContext = appContext
        HostRuntime.context = appContext
        if (!ModulePrefs.isEnabled(appContext)) return

        val apkPath = appContext.packageResourcePath
        val moduleApkPath = m.moduleApplicationInfo.sourceDir
        val versionCode =
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).let {
                if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
            }

        HostRuntime.versionCode = versionCode
        runCatching { RelationSourceImpl.register() }
            .onFailure { ModLog.e("关系数据源注册失败", it) }
        post {
            runCatching { DexKitSupport.init(apkPath, moduleApkPath, versionCode) }
                .onFailure { ModLog.e("DexKit 初始化失败", it) }
            runCatching { FeatureWarmup.warmUpIfNeeded() }
                .onFailure { ModLog.e("适配预热失败", it) }
        }
        collectRelationSnapshot(appContext)
        McpServerHost.start(ModulePrefs.getPort(appContext))
    }

    private fun collectRelationSnapshot(context: Context) {
        if (HostRuntime.processName != context.packageName) return
        Thread {
            repeat(8) {
                val done =
                    runCatching {
                        val out =
                            if (ConfigClient.read(context)?.relationSnapshotEnabled == true) {
                                RelationCollector.collectIfNeeded(
                                    RelationSourceRegistry.source,
                                    ProviderRelationBackend(context),
                                )
                            } else {
                                return@Thread
                            }
                        out == null || out.ok
                    }.getOrElse {
                        ModLog.w("关系快照采集重试", it)
                        false
                    }
                if (done) return@Thread
                runCatching { Thread.sleep(15000L) }
            }
        }.apply {
            isDaemon = true
            name = "dyspark-relation"
        }.start()
    }
}
