package com.tiantong.spark.tools.features.data.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.relation.ProviderRelationBackend
import com.tiantong.spark.app.relation.RelationCollector
import com.tiantong.spark.app.relation.RelationSourceRegistry
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.TimeFmt
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolArg
import com.tiantong.spark.tools.core.inputSchema
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.stringProp
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.core.toolCallIo
import com.tiantong.spark.tools.features.video.bridge.FeedBridge
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONArray
import org.json.JSONObject

private val SLIM_FIELDS =
    listOf("aid", "awemeId", "desc", "author", "statistics", "video", "images", "music", "createTime", "duration", "shareUrl")

internal fun Server.registerDataTools() {
    addDouMcpTool(
        name = "snapshots",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "filter" to stringProp(),
                        "compact" to stringProp(),
                    ),
            ),
        description =
            "读取会话快照（火花/精灵/头像信息）。filter 可选：petElf / hasSpark / needsRenewal / group / noSpark。" +
                "compact 默认 true（省略 avatar/raw 字段），传 compact=false 返回完整快照",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall dataError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall dataError("读取配置失败")
            val filter = request.arguments.stringArg("filter").orEmpty().trim().lowercase()
            val compact = request.arguments.stringArg("compact")?.toBooleanStrictOrNull() ?: true
            val rows = JSONArray()
            var matched = 0
            for (snapshot in cfg.snapshots) {
                val hit =
                    when (filter) {
                        "", "all" -> true
                        "petelf" -> snapshot.petElf
                        "hasspark" -> snapshot.hasSpark
                        "needsrenewal" -> snapshot.needsRenewal
                        "group" -> snapshot.isGroup
                        "nospark" -> !snapshot.hasSpark
                        else -> return@toolCall dataError("不支持的 filter: $filter")
                    }
                if (!hit) continue
                matched++
                val row =
                    JSONObject()
                        .put("conversationId", snapshot.conversationId)
                        .put("name", snapshot.displayName)
                        .put("days", snapshot.days)
                        .put("hasSpark", snapshot.hasSpark)
                        .put("needsRenewal", snapshot.needsRenewal)
                        .put("petElf", snapshot.petElf)
                        .put("isGroup", snapshot.isGroup)
                        .put("peerUid", snapshot.peerUid)
                        .put("updatedAt", snapshot.updatedAt)
                if (!compact) {
                    row.put("remark", snapshot.remark)
                    row.put("avatar", snapshot.avatar)
                    row.put("state", snapshot.state)
                    row.put("stateText", snapshot.stateText)
                    row.put("flameText", snapshot.flameText)
                    row.put("expireText", snapshot.expireText)
                    row.put("petLevel", snapshot.petLevel)
                    row.put("petCloseness", snapshot.petCloseness)
                    row.put("petClosenessTarget", snapshot.petClosenessTarget)
                }
                rows.put(row)
            }
            JSONObject()
                .put("ok", true)
                .put("filter", filter.ifBlank { "all" })
                .put("total", cfg.snapshots.size)
                .put("matched", matched)
                .put("rows", rows)
                .toString()
        }
    }

    addDouMcpTool(
        name = "relationSnapshot",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "collect" to stringProp(),
                        "force" to stringProp(),
                    ),
            ),
        description =
            "关系变化数据：collect=true 时先采集（force=true 强制重采），然后返回已存储的关系快照 JSON",
    ) { request ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo dataError("宿主上下文未就绪")
            val collect = request.arguments.stringArg("collect")?.toBooleanStrictOrNull() ?: false
            val force = request.arguments.stringArg("force")?.toBooleanStrictOrNull() ?: false
            val out = JSONObject().put("ok", true)
            if (collect) {
                val outcome =
                    runCatching {
                        RelationCollector.collectIfNeeded(
                            RelationSourceRegistry.source,
                            ProviderRelationBackend(context),
                            force = force,
                        )
                    }.getOrElse { return@toolCallIo dataError("关系采集失败: ${it.message ?: it.javaClass.simpleName}") }
                out.put("collect", outcome?.let { JSONObject().put("ok", it.ok).put("message", it.message) } ?: JSONObject().put("ok", true).put("message", "今日已采集，跳过"))
            }
            val raw = ConfigClient.readRelationSnapshots(context)
            out.put("data", raw?.let { runCatching { JSONArray(it) }.getOrElse { JSONObject().put("raw", it) } } ?: JSONArray())
            out.toString()
        }
    }

    addDouMcpTool(
        name = "mediaRecords",
        description = "读取媒体明细记录（采集过的作品快照）",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall dataError("宿主上下文未就绪")
            val raw = ConfigClient.readMediaRecords(context)
            val data = raw?.let { runCatching { JSONArray(it) }.getOrElse { JSONArray() } } ?: JSONArray()
            JSONObject().put("ok", true).put("total", data.length()).put("records", data).toString()
        }
    }

    addDouMcpTool(
        name = "mediaCapture",
        description = "采集当前抖音正在播放/可见的作品，写入媒体明细（等价于模块的「采集当前作品」）",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo dataError("宿主上下文未就绪")
            val raw = runCatching { FeedBridge.currentJson() }.getOrNull()
            val obj = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (obj == null || !obj.optBoolean("ok")) {
                return@toolCallIo dataError("当前没有可见作品可采集: ${obj?.optString("error").orEmpty()}")
            }
            val aid = obj.optString("aid").ifBlank { obj.optString("awemeId") }
            val desc = obj.optString("desc")
            val author = obj.optJSONObject("author")?.optString("nickname").orEmpty()
            val slim = JSONObject()
            for (key in SLIM_FIELDS) if (obj.has(key)) slim.put(key, obj.get(key))
            val stamp = TimeFmt.fmt("yyyy-MM-dd HH:mm:ss")
            val record =
                JSONObject()
                    .put("id", "$stamp#$aid")
                    .put("capturedAt", stamp)
                    .put("aid", aid)
                    .put("desc", desc)
                    .put("authorName", author)
                    .put("payload", slim.toString())
            if (!ConfigClient.putMediaRecord(context, record.toString())) {
                return@toolCallIo dataError("写入媒体记录失败")
            }
            ConfigClient.consumeMediaRequest(context)
            JSONObject().put("ok", true).put("record", record).toString()
        }
    }

    addDouMcpTool(
        name = "hostLog",
        description = "读取宿主侧运行日志：hostNote（最近操作轨迹）、wakeLog、hostAliveAt、最近自动轮次时间",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall dataError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall dataError("读取配置失败")
            JSONObject()
                .put("ok", true)
                .put("hostNote", cfg.hostNote)
                .put("hostNoteAt", cfg.hostNoteAt)
                .put("wakeLog", cfg.wakeLog)
                .put("hostAliveAt", cfg.hostAliveAt)
                .put("lastAutoDay", cfg.lastAutoDay)
                .put("lastAutoRunAt", cfg.lastAutoRunAt)
                .put("relationSnapshotEnabled", cfg.relationSnapshotEnabled)
                .put("mediaCaptureRequested", cfg.mediaCaptureRequested)
                .toString()
        }
    }
}

private fun dataError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
