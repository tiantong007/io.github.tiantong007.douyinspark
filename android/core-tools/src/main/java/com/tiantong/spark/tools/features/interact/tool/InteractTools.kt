package com.tiantong.spark.tools.features.interact.tool

import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.errorResult
import com.tiantong.spark.tools.core.requiredArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.host.aweme.CurrentAwemeBridge
import com.tiantong.spark.tools.features.interact.bridge.InteractBridge
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Server.registerInteractTools() {
    addDouMcpTool(
        name = "getCurrentAweme",
        description =
            "获取当前正在播放的作品详情，只在作品详情页打开时有效。" +
                "返回 aid、desc、createTime、userDigg（1=已赞 0=未赞）、awemeType、shareUrl、" +
                "statistics（点赞/评论/播放/分享数）、author（uid/secUid/nickname）",
    ) { _ ->
        withContext(Dispatchers.IO) {
            toolCall { CurrentAwemeBridge.currentAwemeJson() }
        }
    }

    addDouMcpTool(
        name = "diggAweme",
        description =
            "点赞或取消点赞一个作品。awemeId 取自作品详情或作品列表；" +
                "action 取 like（点赞）或 unlike（取消）。" +
                "返回的 alreadyDigged 表示点赞前是否已点过：true=已赞，null=接口未返回点赞态、无法判定（点赞本身幂等，重复点赞无副作用）",
    ) { request ->
        val awemeId = request.requiredArg("awemeId")
        val action = request.requiredArg("action")
        val like =
            when (action) {
                "like" -> true
                "unlike" -> false
                else -> return@addDouMcpTool errorResult("action 只能是 like 或 unlike")
            }
        withContext(Dispatchers.IO) {
            toolCall { InteractBridge.diggAwemeJson(awemeId, like) }
        }
    }

    addDouMcpTool(
        name = "collectAweme",
        description =
            "收藏或取消收藏一个作品。awemeId 取自作品详情或作品列表；" +
                "action 取 collect（收藏）或 uncollect（取消）",
    ) { request ->
        val awemeId = request.requiredArg("awemeId")
        val action = request.requiredArg("action")
        val collect =
            when (action) {
                "collect" -> true
                "uncollect" -> false
                else -> return@addDouMcpTool errorResult("action 只能是 collect 或 uncollect")
            }
        withContext(Dispatchers.IO) {
            toolCall { InteractBridge.collectAwemeJson(awemeId, collect) }
        }
    }
}
