package com.tiantong.spark.tools.features.video.tool

import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolArg
import com.tiantong.spark.tools.core.errorResult
import com.tiantong.spark.tools.core.intArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.stringListArgOrNull
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.features.account.bridge.ProfileBridge
import com.tiantong.spark.tools.features.video.bridge.FeedBridge
import com.tiantong.spark.tools.features.video.bridge.UserAwemeBridge
import com.tiantong.spark.tools.features.video.bridge.VideoBridge
import com.tiantong.spark.tools.features.video.bridge.VideoDeleteBridge
import io.modelcontextprotocol.kotlin.sdk.server.Server
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun Server.registerVideoTools() {
    addDouMcpTool(
        name = "getAwemeDetail",
        description =
            "解析一个作品（视频/图文笔记）的完整数据：标题、类型、统计数据（播放/点赞/评论/分享/收藏）、" +
                "发布时间、图集图片、视频地址等。参数 awemeId 为作品 ID；" +
                "withAuthor（可选，默认 false）是否附带作者资料",
    ) { request ->
        val awemeId =
            request.arguments.stringArg("awemeId")
                ?: return@addDouMcpTool errorResult("缺少 awemeId 参数")
        val withAuthor = request.arguments.boolArg("withAuthor", false)

        withContext(Dispatchers.IO) {
            toolCall { VideoBridge.getVideoDetailJson(awemeId, withAuthor) }
        }
    }

    addDouMcpTool(
        name = "getFeedCurrent",
        description =
            "读取推荐/信息流当前正在播放的那条作品（不进入详情页）。返回 awemeId、uid、secUid、作者、文案、" +
                "统计数据、POI 地名/距离等。用法：先停在推荐流某条视频，再调用；" +
                "withAuthor（可选，默认 false）为 true 时用一次 profile 请求补全作者粉丝/作品/获赞数" +
                "（信息流自带的 author 是精简对象，计数恒为 0）",
    ) { request ->
        val withAuthor = request.arguments.boolArg("withAuthor", false)
        withContext(Dispatchers.IO) {
            toolCall {
                val base = FeedBridge.currentJson()
                if (!withAuthor) {
                    base
                } else {
                    val obj = JSONObject(base)
                    val author = obj.optJSONObject("author")
                    val uid = author?.optString("uid").orEmpty()
                    if (author != null && uid.isNotEmpty()) {
                        val p = runCatching { JSONObject(ProfileBridge.getUserProfileJson(uid, false)) }.getOrNull()
                        if (p != null) {
                            author.put("followerCount", p.optLong("follower_count", author.optLong("followerCount")))
                            author.put("awemeCount", p.optInt("aweme_count", author.optInt("awemeCount")))
                            author.put("totalFavorited", p.optLong("total_favorited", author.optLong("totalFavorited")))
                        }
                    }
                    obj.toString()
                }
            }
        }
    }

    addDouMcpTool(
        name = "getUserAwemes",
        description =
            "获取某个用户发布的作品列表（分页）。参数 uidOrSecUid 支持 uid 或 secUid；" +
                "cursor（可选，默认 0）翻页游标，传上页返回的 nextCursor；count（可选，默认 10）每页条数。" +
                "需要登录。也可用它查询自己刚发布的作品",
    ) { request ->
        val uidOrSecUid =
            request.arguments.stringArg("uidOrSecUid")
                ?: return@addDouMcpTool errorResult("缺少 uidOrSecUid 参数")
        val cursor = request.arguments.stringArg("cursor")?.toLongOrNull() ?: 0L
        val count = request.arguments.intArg("count", 10)
        val keyword = request.arguments.stringArg("keyword") ?: ""

        withContext(Dispatchers.IO) {
            toolCall {
                UserAwemeBridge.getUserAwemesJson(uidOrSecUid, cursor, count, keyword)
            }
        }
    }

    addDouMcpTool(
        name = "getUserLikedAwemes",
        description =
            "获取某个用户「喜欢」列表（TA 点过赞的作品，分页）。参数 uidOrSecUid 支持 uid 或 secUid；" +
                "cursor（可选，默认 0）翻页游标，传上页返回的 nextCursor；count（可选，默认 10）每页条数。需要登录",
    ) { request ->
        val uidOrSecUid =
            request.arguments.stringArg("uidOrSecUid")
                ?: return@addDouMcpTool errorResult("缺少 uidOrSecUid 参数")
        val cursor = request.arguments.stringArg("cursor")?.toLongOrNull() ?: 0L
        val count = request.arguments.intArg("count", 10)

        withContext(Dispatchers.IO) {
            toolCall { UserAwemeBridge.getLikedAwemesJson(uidOrSecUid, cursor, count) }
        }
    }

    addDouMcpTool(
        name = "getUserCollectedAwemes",
        description =
            "获取某个用户「收藏」列表（分页）。参数 uidOrSecUid 支持 uid 或 secUid；" +
                "cursor（可选，默认 0）翻页游标，传上页返回的 nextCursor；count（可选，默认 10）每页条数。需要登录",
    ) { request ->
        val uidOrSecUid =
            request.arguments.stringArg("uidOrSecUid")
                ?: return@addDouMcpTool errorResult("缺少 uidOrSecUid 参数")
        val cursor = request.arguments.stringArg("cursor")?.toLongOrNull() ?: 0L
        val count = request.arguments.intArg("count", 10)

        withContext(Dispatchers.IO) {
            toolCall { UserAwemeBridge.getCollectedAwemesJson(uidOrSecUid, cursor, count) }
        }
    }

    addDouMcpTool(
        name = "deleteAweme",
        description =
            "批量删除自己发布的作品（逐条删除，单条失败不影响其余）。" +
                "awemeIds 为作品 ID 列表（JSON 数组，也接受单个 ID 字符串）。需要登录。" +
                "返回 JSON：results 数组，每项含 id、ok，失败时带 error",
    ) { request ->
        val awemeIds =
            request.arguments.stringListArgOrNull("awemeIds")
                ?: request.arguments
                    .stringArg("awemeIds")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { listOf(it) }
                ?: emptyList()

        withContext(Dispatchers.IO) {
            toolCall { VideoDeleteBridge.deleteAwemesJson(awemeIds) }
        }
    }
}
