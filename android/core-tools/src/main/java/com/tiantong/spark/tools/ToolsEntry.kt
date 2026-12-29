package com.tiantong.spark.tools

import com.tiantong.spark.core.TimeFmt
import android.app.Application
import android.content.Context
import io.github.libxposed.api.XposedModule
import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.relation.ProviderRelationBackend
import com.tiantong.spark.app.relation.RelationCollector
import com.tiantong.spark.app.relation.RelationSourceRegistry
import com.tiantong.spark.tools.features.account.bridge.RelationSourceImpl
import com.tiantong.spark.tools.features.devtool.bridge.ObjectHandles
import com.tiantong.spark.tools.features.devtool.bridge.WatchBridge
import com.tiantong.spark.tools.features.pet.PetAutomation
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

object ToolsEntry {
    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var hostClassLoader: ClassLoader? = null

    @Volatile
    private var appContext: Context? = null

    private val installed = AtomicBoolean(false)
    private val attached = AtomicBoolean(false)
    private val collecting = AtomicBoolean(false)
    private val SLIM_FIELDS =
        listOf("aid", "awemeId", "desc", "createTime", "awemeType", "shareUrl", "duration", "author", "statistics", "video", "music", "textExtra", "images")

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
        runCatching { PetAutomation.onHotReloaded(m, context) }
            .onFailure { ModLog.e("工具层：精灵自动化热重载失败", it) }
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
                val ctx = raw.applicationContext ?: raw
                appContext = ctx
                HostRuntime.context = ctx
                HostRuntime.versionCode = hostVersionCode(ctx)
                if (HostRuntime.processName == ctx.packageName) {
                    runCatching { PetAutomation.bind(m, ctx) }
                        .onFailure { ModLog.e("工具层：精灵自动化绑定失败", it) }
                }
                runCatching { startMcpServer(m, ctx) }
                    .onFailure {
                        ModLog.e("工具层：MCP 启动失败，允许下次 attach 重试", it)
                        attached.set(false)
                    }
            }
            chain.proceed()
        }
        hookHostResume(m)
    }

    private var resumeHookInstalled = false

    private fun hookHostResume(m: XposedModule) {
        if (resumeHookInstalled) return
        resumeHookInstalled = true
        runCatching {
            val onResume = android.app.Activity::class.java.getDeclaredMethod("onResume")
            m.hook(onResume).intercept { chain ->
                chain.proceed()
                appContext?.let { ctx -> onHostResumed(ctx) }
            }
        }.onFailure { ModLog.w("工具层：宿主 onResume 钩子安装失败", it) }
    }

    @Volatile
    private var lastResumeCheckMs = 0L

    private val capturing = AtomicBoolean(false)

    private fun onHostResumed(context: Context) {
        if (HostRuntime.processName != context.packageName) return
        val now = System.currentTimeMillis()
        if (now - lastResumeCheckMs < 3000L) return
        lastResumeCheckMs = now
        runCatching {
            val cfg = ConfigClient.read(context)
            if (cfg?.relationCollectRequested == true || cfg?.relationSnapshotEnabled == true) {
                collectRelationSnapshot(context, cfg)
            }
            if (cfg?.mediaCaptureRequested == true) {
                captureMedia(context, cfg)
            }
            runCatching { PetAutomation.onHostResumed(context, cfg) }
                .onFailure { ModLog.w("工具层：精灵自动化前台检查失败", it) }
        }.onFailure { ModLog.w("工具层：前台补采失败", it) }
    }

    private fun hostVersionCode(context: Context): Long =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        }.getOrDefault(0L)

    @Suppress("DEPRECATION")
    private fun startMcpServer(m: XposedModule, appContext: Context) {
        this.appContext = appContext
        HostRuntime.context = appContext
        if (HostRuntime.processName != appContext.packageName) return
        if (!ModulePrefs.isEnabled(appContext)) return
        val mcpCfg = runCatching { ConfigClient.read(appContext) }.getOrNull()
        if (mcpCfg == null) {
            ModLog.w("工具层：读配置失败，MCP 不启动")
            return
        }
        if (mcpCfg.mcpEnabled == false) return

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
        captureMedia(appContext, mcpCfg)
        McpServerHost.start(ModulePrefs.getPort(appContext))
    }

    private fun captureMedia(context: Context, cfg: SparkConfig?) {
        if (HostRuntime.processName != context.packageName) return
        if (cfg?.mediaCaptureRequested != true) return
        if (!capturing.compareAndSet(false, true)) return
        Thread {
            try {
                runCatching {
                    val raw = currentAwemeForCapture()
                    val obj = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (obj == null || !obj.optBoolean("ok")) return@runCatching
                    val aid = obj.optString("aid").ifBlank { obj.optString("awemeId") }
                    val desc = obj.optString("desc")
                    val author = obj.optJSONObject("author")?.optString("nickname").orEmpty()
                    val slim = JSONObject()
                    for (k in SLIM_FIELDS) {
                        if (obj.has(k)) slim.put(k, obj.get(k))
                    }
                    val stamp = TimeFmt.fmt("yyyy-MM-dd HH:mm:ss")
                    val record =
                        JSONObject().apply {
                            put("id", "$stamp#$aid")
                            put("capturedAt", stamp)
                            put("aid", aid)
                            put("desc", desc)
                            put("authorName", author)
                            put("payload", slim.toString())
                        }
                    if (ConfigClient.putMediaRecord(context, record.toString())) {
                        ConfigClient.consumeMediaRequest(context)
                    }
                }.onFailure { ModLog.w("工具层：媒体采集失败", it) }
            } finally {
                capturing.set(false)
            }
        }.apply {
            isDaemon = true
            name = "dyspark-media"
        }.start()
    }

    private fun currentAwemeForCapture(): String? {
        runCatching { com.tiantong.spark.tools.features.video.bridge.FeedBridge.currentJson() }
            .getOrNull()
            ?.let { if (runCatching { JSONObject(it).optBoolean("ok") }.getOrDefault(false)) return it }
        return com.tiantong.spark.host.aweme.CurrentAwemeBridge.currentAwemeJson()
    }

    private fun collectRelationSnapshot(context: Context, initial: SparkConfig?) {
        if (HostRuntime.processName != context.packageName) return
        if (!collecting.compareAndSet(false, true)) return
        Thread {
            try {
                repeat(8) { attempt ->
                    val cfg = if (attempt == 0) initial else ConfigClient.read(context)
                    val force = cfg?.relationCollectRequested == true
                    if (!force && cfg?.relationSnapshotEnabled != true) return@Thread
                    val out =
                        runCatching {
                            RelationCollector.collectIfNeeded(
                                RelationSourceRegistry.source,
                                ProviderRelationBackend(context),
                                force = force,
                            )
                        }.getOrElse {
                            ModLog.w("关系快照采集重试", it)
                            null
                        }
                    if (out == null || out.ok) {
                        if (force) runCatching { ConfigClient.consumeRelationRequest(context) }
                        return@Thread
                    }
                    runCatching { Thread.sleep(15000L) }
                }
            } catch (t: Throwable) {
                ModLog.w("关系快照采集异常", t)
            } finally {
                collecting.set(false)
            }
        }.apply {
            isDaemon = true
            name = "dyspark-relation"
        }.start()
    }
}
