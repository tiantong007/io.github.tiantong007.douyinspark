package com.tiantong.spark.tools.features.spark.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.TimeFmt
import com.tiantong.spark.host.bridge.refreshSnapshot
import com.tiantong.spark.host.bridge.runAutoRound
import com.tiantong.spark.host.bridge.sendNowAndNotify
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolProp
import com.tiantong.spark.tools.core.inputSchema
import com.tiantong.spark.tools.core.jsonArg
import com.tiantong.spark.tools.core.objectProp
import com.tiantong.spark.tools.core.requiredArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.stringArrayProp
import com.tiantong.spark.tools.core.stringListArg
import com.tiantong.spark.tools.core.stringProp
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.core.toolCallIo
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONArray
import org.json.JSONObject

internal fun Server.registerSparkTools() {
    addDouMcpTool(
        name = "sparkState",
        description =
            "读取续火花状态看板：统计（总数/有火花/待续/精灵/今日已发/固定发/固定不发）、" +
                "闹钟设置、最近自动轮次与每个会话摘要（含 petElf/needsRenewal/sentToday）。只读",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val today = TimeFmt.fmt("yyyy-MM-dd")
            val rows = JSONArray()
            var hasSpark = 0
            var needsRenewal = 0
            var petElf = 0
            var sentToday = 0
            for (snapshot in cfg.snapshots) {
                val sent = cfg.sentDays[snapshot.conversationId] == today
                if (snapshot.hasSpark) hasSpark++
                if (snapshot.needsRenewal) needsRenewal++
                if (snapshot.petElf) petElf++
                if (sent) sentToday++
                rows.put(
                    JSONObject()
                        .put("conversationId", snapshot.conversationId)
                        .put("name", snapshot.displayName)
                        .put("days", snapshot.days)
                        .put("hasSpark", snapshot.hasSpark)
                        .put("needsRenewal", snapshot.needsRenewal)
                        .put("petElf", snapshot.petElf)
                        .put("isGroup", snapshot.isGroup)
                        .put("sentToday", sent),
                )
            }
            JSONObject()
                .put("ok", true)
                .put("enabled", cfg.enabled)
                .put(
                    "counts",
                    JSONObject()
                        .put("total", cfg.snapshots.size)
                        .put("hasSpark", hasSpark)
                        .put("needsRenewal", needsRenewal)
                        .put("petElf", petElf)
                        .put("sentToday", sentToday)
                        .put("forcedRenew", cfg.forcedRenew.size)
                        .put("forcedSkip", cfg.forcedSkip.size),
                )
                .put(
                    "alarm",
                    JSONObject()
                        .put("hour", cfg.alarmHour)
                        .put("minute", cfg.alarmMinute)
                        .put("checkAtAlarmOnly", cfg.checkAtAlarmOnly)
                        .put("checkWindowMinutes", cfg.checkWindowMinutes),
                )
                .put("lastAutoDay", cfg.lastAutoDay)
                .put("lastAutoRunAt", cfg.lastAutoRunAt)
                .put("rows", rows)
                .toString()
        }
    }

    addDouMcpTool(
        name = "sparkRefresh",
        description = "立即刷新会话快照（火花状态、petElf、头像同步）。同步执行并返回结果",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo sparkError("宿主上下文未就绪")
            val outcome = refreshSnapshot(context, syncMedia = true)
            JSONObject().put("ok", outcome.ok).put("detail", outcome.detail).toString()
        }
    }

    addDouMcpTool(
        name = "sparkSend",
        schema =
            inputSchema(
                properties = mapOf("targets" to stringArrayProp()),
                required = listOf("targets"),
            ),
        description =
            "对指定会话立即手动发送续火花消息（targets 为 conversationId 数组，必填且不能为空）。" +
                "会真实发送消息，返回发送结果摘要",
    ) { request ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo sparkError("宿主上下文未就绪")
            val targets = request.arguments.stringListArg("targets").filter { it.isNotBlank() }
            if (targets.isEmpty()) return@toolCallIo sparkError("targets 不能为空（避免误触发全量发送）")
            val line = sendNowAndNotify(context, targets)
            JSONObject().put("ok", true).put("targets", JSONArray(targets)).put("line", line).toString()
        }
    }

    addDouMcpTool(
        name = "sparkAutoRun",
        description = "立即触发一轮自动续火花（后台线程执行，结果写入 hostNote）。不等同于手动发送，会遵守 enabled/固定发/固定不发规则",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            runAutoRound(context)
            JSONObject().put("ok", true).put("started", true).put("note", "已触发自动轮次，结果写入 hostNote").toString()
        }
    }

    addDouMcpTool(
        name = "sparkPin",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "conversationId" to stringProp(),
                        "action" to stringProp(),
                    ),
                required = listOf("conversationId", "action"),
            ),
        description = "设置会话的固定归属：conversationId + action（renew=固定发 / skip=固定不发 / none=清除固定）",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val id = request.requiredArg("conversationId").trim()
            val action = request.requiredArg("action").trim().lowercase()
            if (id.isEmpty()) return@toolCall sparkError("conversationId 不能为空")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val renew = cfg.forcedRenew.toMutableSet()
            val skip = cfg.forcedSkip.toMutableSet()
            when (action) {
                "renew" -> {
                    renew += id
                    skip -= id
                }
                "skip" -> {
                    skip += id
                    renew -= id
                }
                "none" -> {
                    renew -= id
                    skip -= id
                }
                else -> return@toolCall sparkError("action 只能是 renew / skip / none")
            }
            if (!ConfigClient.write(context, cfg.copy(forcedRenew = renew, forcedSkip = skip))) {
                return@toolCall sparkError("写入配置失败")
            }
            JSONObject()
                .put("ok", true)
                .put("conversationId", id)
                .put("action", action)
                .put("forcedRenew", renew.size)
                .put("forcedSkip", skip.size)
                .toString()
        }
    }

    addDouMcpTool(
        name = "sparkTemplates",
        description = "读取续火花模板：groups（分组模板）与 conversations（会话模板）",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            JSONObject()
                .put("ok", true)
                .put("groups", full.optJSONArray("groups") ?: JSONArray())
                .put("conversations", full.optJSONArray("conversations") ?: JSONArray())
                .toString()
        }
    }

    addDouMcpTool(
        name = "sparkTemplateSave",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "group" to objectProp(),
                        "conversation" to objectProp(),
                    ),
            ),
        description =
            "新增或更新续火花模板（按 id 覆盖，缺 id 自动生成）。group：{id?,name,body,variables?,updatedAt?}；" +
                "conversation：{conversationId,inheritFrom?,body,parentHashAtSync?,autoSync?,updatedAt?,variables?}",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val groupElement = request.arguments.jsonArg("group")
            val conversationElement = request.arguments.jsonArg("conversation")
            if (groupElement == null && conversationElement == null) {
                return@toolCall sparkError("group 与 conversation 至少给一个")
            }
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            val saved = JSONArray()
            if (groupElement != null) {
                val group = runCatching { JSONObject(groupElement.toString()) }.getOrElse {
                    return@toolCall sparkError("group 不是合法 JSON 对象")
                }
                val id = group.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }
                group.put("id", id)
                if (!group.has("updatedAt") || group.optLong("updatedAt") <= 0L) group.put("updatedAt", System.currentTimeMillis())
                val groups = full.optJSONArray("groups") ?: JSONArray()
                val out = JSONArray()
                var replaced = false
                for (i in 0 until groups.length()) {
                    val item = groups.optJSONObject(i) ?: continue
                    if (item.optString("id") == id) {
                        out.put(group)
                        replaced = true
                    } else {
                        out.put(item)
                    }
                }
                if (!replaced) out.put(group)
                full.put("groups", out)
                saved.put(JSONObject().put("kind", "group").put("id", id))
            }
            if (conversationElement != null) {
                val conversation = runCatching { JSONObject(conversationElement.toString()) }.getOrElse {
                    return@toolCall sparkError("conversation 不是合法 JSON 对象")
                }
                val id = conversation.optString("conversationId").ifBlank { return@toolCall sparkError("conversation 缺少 conversationId") }
                if (!conversation.has("updatedAt") || conversation.optLong("updatedAt") <= 0L) conversation.put("updatedAt", System.currentTimeMillis())
                val conversations = full.optJSONArray("conversations") ?: JSONArray()
                val out = JSONArray()
                var replaced = false
                for (i in 0 until conversations.length()) {
                    val item = conversations.optJSONObject(i) ?: continue
                    if (item.optString("conversationId") == id) {
                        out.put(conversation)
                        replaced = true
                    } else {
                        out.put(item)
                    }
                }
                if (!replaced) out.put(conversation)
                full.put("conversations", out)
                saved.put(JSONObject().put("kind", "conversation").put("id", id))
            }
            if (!ConfigClient.write(context, ConfigCodec.decode(full.toString()))) {
                return@toolCall sparkError("写入配置失败")
            }
            JSONObject().put("ok", true).put("saved", saved).toString()
        }
    }

    addDouMcpTool(
        name = "sparkTemplateDelete",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "kind" to stringProp(),
                        "id" to stringProp(),
                    ),
                required = listOf("kind", "id"),
            ),
        description = "删除续火花模板：kind=group|conversation，id=模板 id（会话模板为 conversationId）",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val kind = request.requiredArg("kind").trim().lowercase()
            val id = request.requiredArg("id").trim()
            if (id.isEmpty()) return@toolCall sparkError("id 不能为空")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            val removed: Boolean
            if (kind == "group") {
                val arr = full.optJSONArray("groups") ?: JSONArray()
                val out = JSONArray()
                var hit = false
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (item.optString("id") == id) hit = true else out.put(item)
                }
                full.put("groups", out)
                removed = hit
            } else if (kind == "conversation") {
                val arr = full.optJSONArray("conversations") ?: JSONArray()
                val out = JSONArray()
                var hit = false
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (item.optString("conversationId") == id) hit = true else out.put(item)
                }
                full.put("conversations", out)
                removed = hit
            } else {
                return@toolCall sparkError("kind 只能是 group 或 conversation")
            }
            if (!removed) return@toolCall sparkError("未找到模板: $id")
            if (!ConfigClient.write(context, ConfigCodec.decode(full.toString()))) {
                return@toolCall sparkError("写入配置失败")
            }
            JSONObject().put("ok", true).put("kind", kind).put("id", id).put("removed", true).toString()
        }
    }

    addDouMcpTool(
        name = "sparkSettings",
        description = "读取续火花相关设置（开关、唤醒时间、窗口、重试、运行模式、精灵自动开关、renewRules）",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            val out = JSONObject()
            for (key in SETTING_KEYS) if (full.has(key)) out.put(key, full.opt(key))
            JSONObject().put("ok", true).put("settings", out).toString()
        }
    }

    addDouMcpTool(
        name = "sparkSettingsUpdate",
        schema =
            inputSchema(
                properties = mapOf("patch" to objectProp()),
                required = listOf("patch"),
            ),
        description =
            "更新续火花设置（仅允许白名单字段：enabled/alarmHour/alarmMinute/checkAtAlarmOnly/checkWindowMinutes/" +
                "launchMode/afterRunAction/muteDuringRun/retry*/renewRules/mcpEnabled/petAutoFeed/petAutoTask/petAutoClaimCloseness）",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall sparkError("宿主上下文未就绪")
            val patchElement = request.arguments.jsonArg("patch") ?: return@toolCall sparkError("缺少 patch")
            val patch = runCatching { JSONObject(patchElement.toString()) }.getOrElse {
                return@toolCall sparkError("patch 不是合法 JSON 对象")
            }
            val rejected = patch.keys().asSequence().filter { it !in SETTING_KEYS }.toList()
            if (rejected.isNotEmpty()) return@toolCall sparkError("不支持的字段: ${rejected.joinToString(", ")}")
            val cfg = ConfigClient.read(context) ?: return@toolCall sparkError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            for (key in patch.keys()) full.put(key, patch.opt(key) ?: JSONObject.NULL)
            if (!ConfigClient.write(context, ConfigCodec.decode(full.toString()))) {
                return@toolCall sparkError("写入配置失败")
            }
            JSONObject().put("ok", true).put("updated", patch.keys().asSequence().toList()).toString()
        }
    }
}

private val SETTING_KEYS =
    setOf(
        "enabled",
        "mcpEnabled",
        "alarmHour",
        "alarmMinute",
        "alarmAsked",
        "checkAtAlarmOnly",
        "checkWindowMinutes",
        "launchMode",
        "afterRunAction",
        "muteDuringRun",
        "retryEnabled",
        "retryStartHour",
        "retryStartMinute",
        "retryRepeatCount",
        "retryIntervalMin",
        "retryMaxRounds",
        "renewRules",
        "petAutoFeed",
        "petAutoTask",
        "petAutoClaimCloseness",
    )

private fun sparkError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
