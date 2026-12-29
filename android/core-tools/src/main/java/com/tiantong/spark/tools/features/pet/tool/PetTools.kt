package com.tiantong.spark.tools.features.pet.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.tools.core.stringArrayProp
import com.tiantong.spark.tools.core.boolProp
import com.tiantong.spark.tools.core.inputSchema
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.core.toolCallIo
import com.tiantong.spark.tools.features.pet.PetAutomation
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONObject

internal fun Server.registerPetTools() {
    addDouMcpTool(
        name = "petState",
        description =
            "读取精灵缓存状态：state（pets/food/closeness/sparkBalance/selectedConversationShortId 等；" +
                "pets.name 优先备注名，无备注回退昵称）与 lastResult。只读配置，不发请求",
    ) { _ ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall petToolError("宿主上下文未就绪")
            val cfg = ConfigClient.read(context) ?: return@toolCall petToolError("读取配置失败")
            JSONObject()
                .put("ok", true)
                .put("state", petToolState(cfg.petStateJson))
                .put("lastResult", cfg.petLastResult)
                .put("dailyDate", cfg.petDailyDate)
                .put("dailyResult", cfg.petDailyResult)
                .toString()
        }
    }

    addDouMcpTool(
        name = "petRefresh",
        description =
            "立即在宿主进程执行精灵刷新（get_list_by_uid 全局精灵列表 / feed/get 免费食物 + 火星余额 + 亲密度/等级），返回刷新后的 state 与 lastResult。" +
                "等价于模块精灵页点「刷新」",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo petToolError("宿主上下文未就绪")
            PetAutomation.refreshNow(context)
        }
    }

    addDouMcpTool(
        name = "petFeed",
        description =
            "立即执行一次精灵喂养：使用 feed/get 里 price=0 且非多闪专属的免费食物（优先辣条 88204），" +
                "逐只核对最新食物和喂养状态，跳过需付费或今日已喂养的精灵，不消耗火星",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo petToolError("宿主上下文未就绪")
            PetAutomation.feedNow(context)
        }
    }

    addDouMcpTool(
        name = "petCloseness",
        description = "立即执行一次精灵亲密度互动与领取（behavior 102 互动 + is_claimable 领取）",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo petToolError("宿主上下文未就绪")
            PetAutomation.closenessNow(context)
        }
    }

    addDouMcpTool(
        name = "petTask",
        description =
            "从宿主缓存同步当前精灵的赚火星任务、进度与奖励，不提交任务或领取。需要先执行 petRefresh",
    ) { _ ->
        toolCallIo {
            val context = HostRuntime.context ?: return@toolCallIo petToolError("宿主上下文未就绪")
            PetAutomation.taskNow(context)
        }
    }

    addDouMcpTool(
        name = "petAuto",
        schema =
            inputSchema(
                properties =
                    mapOf(
                        "enabled" to boolProp(),
                        "jobs" to stringArrayProp(),
                        "all" to boolProp(),
                        "ids" to stringArrayProp(),
                    ),
            ),
        description =
            "读取或整体保存每日首次打开抖音时的精灵任务。无参数只读，保存需同时传 enabled、jobs（feed 免费喂养、play 互动、claim 领取亲密度、spark 仅领取已达成的火星奖励）、all（全部精灵）、ids（指定精灵会话短 ID 字符串数组）。开启时至少选择一项任务，非全部时至少指定一只",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall petToolError("宿主上下文未就绪")
            val args = request.arguments
            val updated = !args.isNullOrEmpty()
            if (updated) {
                val plan = runCatching { PetDailyPlan.parse(JSONObject(kotlinx.serialization.json.JsonObject(args.orEmpty()).toString())) }
                    .getOrElse { return@toolCall petToolError("请提供有效的 enabled、jobs、all、ids 完整设置") }
                if (!ConfigClient.petUpdate(context, JSONObject().put("petDailyPlan", plan.toJson()))) {
                    return@toolCall petToolError("写入配置失败")
                }
            }
            val cfg = ConfigClient.read(context) ?: return@toolCall petToolError("读取配置失败")
            cfg.petDailyPlan.toJson().put("ok", true).put("updated", updated)
                .put("dailyDate", cfg.petDailyDate).put("dailyResult", cfg.petDailyResult).toString()
        }
    }
}

private fun petToolError(message: String): String = JSONObject().put("ok", false).put("error", message).toString()

private fun petToolState(text: String): JSONObject =
    if (text.isBlank()) {
        JSONObject()
    } else {
        runCatching { JSONObject(text) }.getOrElse { JSONObject() }
    }
