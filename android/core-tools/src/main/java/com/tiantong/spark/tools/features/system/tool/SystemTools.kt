package com.tiantong.spark.tools.features.system.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.TimeFmt
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.ToolRegistry
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.toolCall
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONArray
import org.json.JSONObject

internal fun Server.registerSystemTools() {
    addDouMcpTool(
        name = "getCurrentTime",
        description =
            "获取抖音设备上的当前时间（本地时区）。" +
                "format（可选）：iso=yyyy-MM-dd HH:mm:ss（默认）、ms=毫秒时间戳、s=秒时间戳，" +
                "或任意 SimpleDateFormat 模式（如 yyyy-MM-dd、HH:mm:ss）。" +
                "抖音数据库的时间字段大多是毫秒时间戳（13 位数字）；个别字段（如火花 ext）是秒（10 位）。" +
                "换算时先看位数判断单位",
    ) { request ->
        val format = request.arguments.stringArg("format") ?: "iso"
        toolCall {
            val now = System.currentTimeMillis()
            val zone =
                java.util.TimeZone
                    .getDefault()
                    .id
            val iso =
                TimeFmt.fmt("yyyy-MM-dd HH:mm:ss", java.util.Date(now))
            val millis =
                when (format) {
                    "ms" -> {
                        now.toString()
                    }

                    "s" -> {
                        (now / 1000).toString()
                    }

                    "iso" -> {
                        iso
                    }

                    else -> {
                        runCatching {
                            java.text.SimpleDateFormat(format, java.util.Locale.getDefault()).format(java.util.Date(now))
                        }.getOrElse { return@toolCall timeError("不支持的格式: $format") }
                    }
                }
            JSONObject()
                .put("ok", true)
                .put("time", millis)
                .put("iso", iso)
                .put("millis", now)
                .put("timezone", zone)
                .toString()
        }
    }

    addDouMcpTool(
        name = "diagnostics",
        description =
            "一站式自检：宿主/模块版本、配置与快照健康度（快照数/精灵数/空头像/缺名/待续）、" +
                "精灵状态摘要（pets/tasks/选中会话/火星余额/最近结果）、宿主日志长度、已注册工具数。只读",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall systemError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall systemError("读取配置失败")
            val hostInfo =
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            val hostVersionName = hostInfo?.versionName.orEmpty()
            val hostVersionCode =
                hostInfo?.let { info ->
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        info.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        info.versionCode.toLong()
                    }
                } ?: HostRuntime.versionCode
            val petState = runCatching { JSONObject(cfg.petStateJson) }.getOrNull() ?: JSONObject()
            val pets = petState.optJSONArray("pets") ?: JSONArray()
            val tasks = petState.optJSONArray("tasks") ?: JSONArray()
            JSONObject()
                .put("ok", true)
                .put("processName", HostRuntime.processName)
                .put("toolCount", ToolRegistry.names().size)
                .put(
                    "host",
                    JSONObject()
                        .put("packageName", context.packageName)
                        .put("versionName", hostVersionName)
                        .put("versionCode", hostVersionCode),
                )
                .put("module", moduleInfo(context))
                .put(
                    "config",
                    JSONObject()
                        .put("snapshots", cfg.snapshots.size)
                        .put("petElf", cfg.snapshots.count { it.petElf })
                        .put("hasSpark", cfg.snapshots.count { it.hasSpark })
                        .put("needsRenewal", cfg.snapshots.count { it.needsRenewal })
                        .put("emptyAvatar", cfg.snapshots.count { it.avatar.isBlank() })
                        .put("missingName", cfg.snapshots.count { it.name.isBlank() && it.remark.isBlank() })
                        .put("groups", cfg.groups.size)
                        .put("conversations", cfg.conversations.size)
                        .put("hostNoteLength", cfg.hostNote.length)
                        .put("wakeLogLength", cfg.wakeLog.length)
                        .put("hostAliveAt", cfg.hostAliveAt)
                        .put("lastAutoDay", cfg.lastAutoDay)
                        .put("lastAutoRunAt", cfg.lastAutoRunAt),
                )
                .put(
                    "pet",
                    JSONObject()
                        .put("pets", pets.length())
                        .put("tasks", tasks.length())
                        .put("hasSelected", petState.optString("selectedConversationShortId").isNotBlank())
                        .put("sparkBalance", petState.opt("sparkBalance") ?: JSONObject.NULL)
                        .put("closeness", petState.opt("closeness") ?: JSONObject.NULL)
                        .put("error", petState.optString("error"))
                        .put("updatedAt", petState.optLong("updatedAt"))
                        .put("lastResult", cfg.petLastResult)
                        .put("autoFeed", cfg.petAutoFeed)
                        .put("autoTask", cfg.petAutoTask)
                        .put("autoClaimCloseness", cfg.petAutoClaimCloseness),
                )
                .toString()
        }
    }
}

private fun timeError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()

private fun systemError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()

private val MODULE_PACKAGES = listOf("io.github.tiantong007.douyinpro", "io.github.tiantong007.douyinspark")

private fun moduleInfo(context: android.content.Context): JSONObject {
    val pm = context.packageManager
    for (pkg in MODULE_PACKAGES) {
        val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: continue
        val code =
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        return JSONObject()
            .put("packageName", pkg)
            .put("versionName", info.versionName ?: "")
            .put("versionCode", code)
    }
    return JSONObject()
}
