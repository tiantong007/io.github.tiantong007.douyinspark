package com.tiantong.spark.tools

import com.tiantong.spark.core.DouToastHelper
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.tools.core.ToolRegistry
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.features.account.tool.registerAccountTools
import com.tiantong.spark.tools.features.comment.tool.registerCommentPublishTools
import com.tiantong.spark.tools.features.comment.tool.registerCommentTools
import com.tiantong.spark.tools.features.config.tool.registerConfigTools
import com.tiantong.spark.tools.features.data.tool.registerDataTools
import com.tiantong.spark.tools.features.database.tool.registerDatabaseTools
import com.tiantong.spark.tools.features.devtool.tool.registerDevtoolRuntimeTools
import com.tiantong.spark.tools.features.devtool.tool.registerDevtoolSearchTools
import com.tiantong.spark.tools.features.devtool.tool.registerDevtoolWatchTools
import com.tiantong.spark.tools.features.im.tool.registerImTools
import com.tiantong.spark.tools.features.interact.tool.registerInteractTools
import com.tiantong.spark.tools.features.notice.tool.registerNoticeTools
import com.tiantong.spark.tools.features.pet.tool.registerPetTools
import com.tiantong.spark.tools.features.publish.tool.registerPublishTools
import com.tiantong.spark.tools.features.search.tool.registerSearchTools
import com.tiantong.spark.tools.features.spark.tool.registerSparkTools
import com.tiantong.spark.tools.features.system.tool.registerSystemTools
import com.tiantong.spark.tools.features.video.tool.registerVideoTools
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

object McpServerHost {

    private const val PROBE_INTERVAL_MS = 20_000L

    private const val PROBE_CONNECT_TIMEOUT_MS = 1_000

    private const val PROBE_READ_TIMEOUT_MS = 2_000

    private const val ENGINE_STOP_GRACE_MS = 500L
    private const val ENGINE_STOP_TIMEOUT_MS = 3_000L

    private const val WATCHDOG_JOIN_MS = 2_000L

    private const val MAX_BACKOFF_MS = 300_000L

    @Volatile
    private var started = false

    private var launchSeq = 0L

    private var engine: io.ktor.server.engine.EmbeddedServer<*, *>? = null

    private var launcher: java.util.concurrent.ExecutorService? = null

    @Volatile
    private var watchdog: Thread? = null

    @Volatile
    private var activeToken = ""

    fun start(port: Int) {
        synchronized(this) {
            if (started) return
            val exec =
                launcher?.takeIf { !it.isShutdown }
                    ?: java.util.concurrent.Executors
                        .newSingleThreadExecutor { runnable ->
                            Thread(runnable).apply { isDaemon = true }
                        }.also { launcher = it }
            val seq = ++launchSeq
            exec.execute { startBlocking(port, seq, notify = true) }
        }

        ensureWatchdog(port)
    }

    fun stop() {
        val (watch, exec, server) =
            synchronized(this) {
                launchSeq++
                val w = watchdog
                watchdog = null
                val l = launcher
                launcher = null
                val e = engine
                engine = null
                started = false
                Triple(w, l, e)
            }

        watch?.interrupt()
        runCatching { watch?.join(WATCHDOG_JOIN_MS) }
        exec?.shutdownNow()
        runCatching { server?.stop(1_000, 5_000) }
    }

    private fun ensureWatchdog(port: Int) {
        synchronized(this) {
            if (watchdog?.isAlive == true) return
            val thread = Thread({ watchdogLoop(port) }, "douyinspark-watchdog")
            thread.isDaemon = true

            watchdog = thread
            thread.start()
        }
    }

    private fun watchdogLoop(port: Int) {
        val self = Thread.currentThread()
        var failStreak = 0
        var delayMs = PROBE_INTERVAL_MS
        while (watchdog === self && !self.isInterrupted) {
            try {
                Thread.sleep(delayMs)
            } catch (_: InterruptedException) {
                return
            }
            if (watchdog !== self) return
            if (probe(port)) {
                failStreak = 0
                delayMs = PROBE_INTERVAL_MS
                continue
            }
            failStreak++
            ModLog.w("MCP：健康检查失败（连续 $failStreak 次），重建服务")
            restart(port)

            if (probe(port)) {
                failStreak = 0
                delayMs = PROBE_INTERVAL_MS
                continue
            }
            delayMs = backoffMs(failStreak)
        }
    }

    private fun backoffMs(streak: Int): Long {
        val shift = (streak - 1).coerceIn(0, 4)
        return (PROBE_INTERVAL_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
    }

    private fun probe(port: Int): Boolean =
        runCatching {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress("127.0.0.1", port), PROBE_CONNECT_TIMEOUT_MS)
                socket.soTimeout = PROBE_READ_TIMEOUT_MS
                val token = activeToken
                val request =
                    buildString {
                        append("GET /health HTTP/1.1\r\n")
                        append("Host: 127.0.0.1\r\n")
                        if (token.isNotEmpty()) append("Authorization: Bearer $token\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                socket.getOutputStream().apply {
                    write(request.toByteArray(Charsets.US_ASCII))
                    flush()
                }
                val statusLine = socket.getInputStream().bufferedReader().readLine()
                statusLine != null && statusLine.contains(" 200")
            }
        }.getOrDefault(false)

    private fun restart(port: Int) {
        val (old, seq) =
            synchronized(this) {
                val e = engine
                engine = null
                started = false
                e to ++launchSeq
            }
        runCatching { old?.stop(ENGINE_STOP_GRACE_MS, ENGINE_STOP_TIMEOUT_MS) }
            .onFailure { ModLog.w("MCP：旧引擎停止异常", it) }
        if (watchdog !== Thread.currentThread()) return
        startBlocking(port, seq, notify = false)
    }

    private fun startBlocking(
        port: Int,
        seq: Long,
        notify: Boolean,
    ) {

        var portFree = false
        for (attempt in 1..3) {
            portFree =
                runCatching {
                    java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).use { }
                }.isSuccess
            if (portFree) break
            try {
                Thread.sleep(500)
            } catch (_: InterruptedException) {
                return
            }
        }
        if (!portFree) {
            ModLog.e("MCP：端口 $port 持续被占用，放弃启动")
            return
        }

        synchronized(this) {
            if (started || seq != launchSeq) return
            try {
                startInternal(port, notify)
                started = true
            } catch (t: Throwable) {
                ModLog.e("MCP：服务启动失败", t)
            }
        }
    }

    private fun startInternal(
        port: Int,
        notify: Boolean,
    ) {
        val context =
            com.tiantong.spark.core.HostRuntime
                .requireContext()
        val token = ModulePrefs.getToken(context)
        if (token.isEmpty()) ModLog.w("MCP：访问令牌为空，19320 无鉴权（需在设置里配置 token）")

        val server =
            Server(
                serverInfo = Implementation(name = "douyinspark", version = "1.1"),
                options =
                    ServerOptions(
                        capabilities =
                            ServerCapabilities(
                                tools = ServerCapabilities.Tools(listChanged = false),
                            ),
                    ),
            )

        registerTools(server)

        val serverEngine =
            embeddedServer(CIO, host = "127.0.0.1", port = port) {

                installAuth(token)
                routing { installRoutes() }
                mcpStreamableHttp { server }
            }
        serverEngine.start(wait = false)
        engine = serverEngine
        activeToken = token

        if (notify) DouToastHelper.show(context, "抖M：服务已启动（端口 $port）")
        ModLog.i("MCP：服务已启动，端口 $port")
    }

    private fun io.ktor.server.application.Application.installAuth(token: String) {
        if (token.isEmpty()) return
        intercept(ApplicationCallPipeline.Plugins) {
            if (call.request.path().startsWith("/internal/")) return@intercept
            if (call.request.header("Authorization") != "Bearer $token") {
                call.respondText("unauthorized", status = HttpStatusCode.Unauthorized)
                finish()
            }
        }
    }

    private fun io.ktor.server.routing.Routing.installRoutes() {

            post("/internal/pet/{id}") {
                val id = call.parameters["id"].orEmpty()
                val reply = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val ctx = com.tiantong.spark.core.HostRuntime.requireContext()
                    val request = com.tiantong.spark.app.config.ConfigClient.takePetAction(ctx, id)
                    if (request == null) {
                        org.json.JSONObject().put("ok", false).put("error", "操作已过期，请重新确认").toString()
                    } else {
                        com.tiantong.spark.tools.features.pet.PetAutomation.fromPage(ctx, org.json.JSONObject(request))
                    }
                }
                call.respondText(reply, ContentType.Application.Json)
            }

            post("/internal/relation/collect") {
                val outcome =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                            val ctx = com.tiantong.spark.core.HostRuntime.requireContext()
                            com.tiantong.spark.app.relation.RelationCollector.collectIfNeeded(
                                com.tiantong.spark.app.relation.RelationSourceRegistry.source,
                                com.tiantong.spark.app.relation.ProviderRelationBackend(ctx),
                                force = true,
                            )
                        }.getOrNull()
                    }
                if (outcome == null) {
                    call.respondText(
                        org.json.JSONObject().put("ok", false).put("error", "采集失败（宿主未就绪或数据源不可用）").toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.InternalServerError,
                    )
                } else {
                    call.respondText(
                        org.json.JSONObject()
                            .put("ok", outcome.ok)
                            .put("message", outcome.message)
                            .put("error", if (outcome.ok) "" else outcome.message)
                            .toString(),
                        ContentType.Application.Json,
                        if (outcome.ok) HttpStatusCode.OK else HttpStatusCode.InternalServerError,
                    )
                }
            }

            get("/api") {
                call.respondText(
                    org.json
                        .JSONObject()
                        .put("ok", true)
                        .put("tools", org.json.JSONArray(ToolRegistry.names()))
                        .toString(),
                    ContentType.Application.Json,
                )
            }

            get("/health") {
                call.respondText("{\"ok\":true}", ContentType.Application.Json)
            }

            post("/api/{name}") {
                val name = call.parameters["name"].orEmpty()
                val body = call.receiveText()
                val arguments =
                    if (body.isBlank()) {
                        null
                    } else {
                        val parsed = runCatching { Json.parseToJsonElement(body).jsonObject }
                        if (parsed.isFailure) {
                            call.respondText(
                                org.json.JSONObject().put("ok", false).put("error", "请求体不是合法 JSON: " + parsed.exceptionOrNull()).toString(),
                                ContentType.Application.Json,
                                HttpStatusCode.BadRequest,
                            )
                            return@post
                        }
                        parsed.getOrNull()
                    }
                val result =
                    try {
                        ToolRegistry.call(name, arguments)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        call.respondText(
                            org.json.JSONObject().put("ok", false).put("error", t.toString()).toString(),
                            ContentType.Application.Json,
                            HttpStatusCode.InternalServerError,
                        )
                        return@post
                    }
                if (result == null) {
                    call.respondText(
                        org.json
                            .JSONObject()
                            .put("ok", false)
                            .put("error", "未知工具: $name")
                            .toString(),
                        ContentType.Application.Json,
                        HttpStatusCode.NotFound,
                    )
                } else {
                    val text = result.content.filterIsInstance<TextContent>().joinToString("") { it.text }
                    call.respondText(text, ContentType.Application.Json)
                }
            }
    }

    private fun registerTools(server: Server) {
        server.addDouMcpTool(
            name = "ping",
            description = "测试抖M服务是否存活，返回 pong",
        ) { _ ->
            CallToolResult(content = listOf(TextContent(text = "pong")))
        }

        val registrations =
            mutableListOf<Pair<String, Server.() -> Unit>>(
                "account" to { registerAccountTools() },
                "video" to { registerVideoTools() },
                "im" to { registerImTools() },
                "interact" to { registerInteractTools() },
                "comment" to { registerCommentTools() },
                "comment_publish" to { registerCommentPublishTools() },
                "publish" to { registerPublishTools() },
                "search" to { registerSearchTools() },
                "notice" to { registerNoticeTools() },
                "system" to { registerSystemTools() },
                "database" to { registerDatabaseTools() },
                "pet" to { registerPetTools() },
                "config" to { registerConfigTools() },
                "spark" to { registerSparkTools() },
                "data" to { registerDataTools() },
            )

        registrations += "devtool_search" to { registerDevtoolSearchTools() }
        registrations += "devtool_runtime" to { registerDevtoolRuntimeTools() }
        registrations += "devtool_watch" to { registerDevtoolWatchTools() }
        for ((name, register) in registrations) {
            runCatching { register(server) }
                .onFailure { ModLog.e("MCP：$name 工具注册失败", it) }
        }
    }
}
