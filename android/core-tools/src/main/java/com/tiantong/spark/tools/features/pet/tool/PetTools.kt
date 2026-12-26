package com.tiantong.spark.tools.features.pet.tool

import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolArgOrNull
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
                .put("refreshRequested", cfg.petRefreshRequested)
                .put("feedRequested", cfg.petFeedRequested)
                .put("closenessRequested", cfg.petClosenessRequested)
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
                "以 GetBatchFeedInfo 的可喂养列表调用 BatchFeed；price>0 或今日无可喂养精灵会跳过，不消耗火星",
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
            "立即同步精灵任务列表（触发宿主成就刷新，事件回写 tasks 到 state）。" +
                "需要先有 selectedConversationFullId，没有就先执行 petRefresh",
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
                        "petAutoFeed" to boolProp(),
                        "petAutoTask" to boolProp(),
                        "petAutoClaimCloseness" to boolProp(),
                    ),
            ),
        description =
            "读取或修改精灵自动任务开关：petAutoFeed（每日自动喂养，只喂免费食物）/" +
                "petAutoTask（每日任务同步）/ petAutoClaimCloseness（每日亲密度领取）。" +
                "不传参数只读；传任一字段即按字段更新（原子 patch）",
    ) { request ->
        toolCall {
            val context = HostRuntime.context ?: return@toolCall petToolError("宿主上下文未就绪")
            val feed = request.arguments.boolArgOrNull("petAutoFeed")
            val task = request.arguments.boolArgOrNull("petAutoTask")
            val closeness = request.arguments.boolArgOrNull("petAutoClaimCloseness")
            val updated = feed != null || task != null || closeness != null
            if (updated) {
                val patch = JSONObject()
                if (feed != null) patch.put("petAutoFeed", feed)
                if (task != null) patch.put("petAutoTask", task)
                if (closeness != null) patch.put("petAutoClaimCloseness", closeness)
                if (!ConfigClient.petUpdate(context, patch)) return@toolCall petToolError("写入配置失败")
            }
            val cfg = ConfigClient.read(context) ?: return@toolCall petToolError("读取配置失败")
            JSONObject()
                .put("ok", true)
                .put("updated", updated)
                .put("petAutoFeed", cfg.petAutoFeed)
                .put("petAutoTask", cfg.petAutoTask)
                .put("petAutoClaimCloseness", cfg.petAutoClaimCloseness)
                .toString()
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
