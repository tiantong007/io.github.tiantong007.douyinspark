package com.tiantong.spark.tools.features.config.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolProp
import com.tiantong.spark.tools.core.inputSchema
import com.tiantong.spark.tools.core.jsonArg
import com.tiantong.spark.tools.core.objectProp
import com.tiantong.spark.tools.core.requiredArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.stringProp
import com.tiantong.spark.tools.core.toolCall
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONObject

internal fun Server.registerConfigTools() {
    addDouMcpTool(
        name = "configRead",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "section" to stringProp(),
                        "pretty" to boolProp(),
                    ),
            ),
        description =
            "读取模块配置（与模块 UI 同一份 config）。section 可选：只返回该顶层字段（如 snapshots / groups / conversations / petStateJson 等）。" +
                "默认返回完整配置 JSON",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall configError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall configError("读取配置失败")
            val full = JSONObject(ConfigCodec.encode(cfg))
            val section = request.arguments.stringArg("section")
            if (!section.isNullOrBlank()) {
                if (!full.has(section)) return@toolCall configError("配置里没有字段: $section")
                JSONObject()
                    .put("ok", true)
                    .put("section", section)
                    .put("value", full.opt(section) ?: JSONObject.NULL)
                    .toString()
            } else {
                JSONObject().put("ok", true).put("config", full).toString()
            }
        }
    }

    addDouMcpTool(
        name = "configUpdate",
        schema =
            inputSchema(
                properties = mapOf("patch" to objectProp()),
                required = listOf("patch"),
            ),
        description =
            "按顶层字段合并更新配置：patch 为 JSON 对象，只覆盖 patch 里出现的字段（未出现的保持不变）。" +
                "例：{\"alarmHour\":0,\"alarmMinute\":0,\"checkAtAlarmOnly\":true}。会真实写入配置，请谨慎",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall configError("宿主上下文未就绪")
            val patchElement = request.arguments.jsonArg("patch") ?: return@toolCall configError("缺少 patch")
            val patch = runCatching { JSONObject(patchElement.toString()) }.getOrElse {
                return@toolCall configError("patch 不是合法 JSON 对象")
            }
            if (patch.length() == 0) return@toolCall configError("patch 为空")
            val cfg = ConfigClient.read(context) ?: return@toolCall configError("读取配置失败")
            val merged = JSONObject(ConfigCodec.encode(cfg))
            for (key in patch.keys()) merged.put(key, patch.opt(key) ?: JSONObject.NULL)
            val next = ConfigCodec.decode(merged.toString())
            if (!ConfigClient.write(context, next)) return@toolCall configError("写入配置失败")
            JSONObject()
                .put("ok", true)
                .put("updated", patch.keys().asSequence().toList())
                .toString()
        }
    }
}

private fun configError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
