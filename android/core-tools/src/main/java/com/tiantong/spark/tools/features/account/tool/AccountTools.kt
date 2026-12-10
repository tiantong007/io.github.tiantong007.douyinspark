package com.tiantong.spark.tools.features.account.tool

import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolArg
import com.tiantong.spark.tools.core.errorResult
import com.tiantong.spark.tools.core.intArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.stringListArgOrNull
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.core.UiListBridge
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.account.bridge.ProfileBridge
import com.tiantong.spark.tools.features.account.bridge.RelationListBridge
import com.tiantong.spark.tools.features.account.bridge.VisitorListBridge
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal fun Server.registerAccountTools() {
    addDouMcpTool(
        name = "getUserAccounts",
        description = "获取当前已登录的抖音账号列表（uid、是否当前账号）",
    ) { _ ->
        withContext(Dispatchers.IO) {
            toolCall { AccountToolBridge.getUserAccountsJson() }
        }
    }

    addDouMcpTool(
        name = "switchAccount",
        description = "切换当前登录账号。参数 targetUid 从 getUserAccounts 的结果里取",
    ) { request ->
        val targetUid =
            request.arguments.stringArg("targetUid")
                ?: return@addDouMcpTool errorResult("缺少 targetUid 参数")
        withContext(Dispatchers.IO) {
            toolCall { AccountToolBridge.switchAccount(targetUid) }
        }
    }

    addDouMcpTool(
        name = "getUserProfile",
        description =
            "获取任意用户的资料（昵称、头像、粉丝数、简介、age 等）。" +
                "参数 uidOrSecUid 支持 uid 或 secUid（自动识别）；查当前登录账号详情也用它；" +
                "full（可选，默认 false）为 true 时递归展开全部字段（含嵌套对象与数组）",
    ) { request ->
        val uidOrSecUid =
            request.arguments.stringArg("uidOrSecUid")
                ?: return@addDouMcpTool errorResult("缺少 uidOrSecUid 参数")
        val full = request.arguments.boolArg("full", false)
        withContext(Dispatchers.IO) {
            toolCall { ProfileBridge.getUserProfileJson(uidOrSecUid, full) }
        }
    }

    addDouMcpTool(
        name = "getSelfProfile",
        description =
            "获取当前登录账号自己的资料（昵称、粉丝、简介、age 等，无需传 uid）。" +
                "full（可选，默认 false）为 true 时递归展开全部字段",
    ) { request ->
        val full = request.arguments.boolArg("full", false)
        withContext(Dispatchers.IO) {
            toolCall { AccountToolBridge.getSelfProfileJson(full) }
        }
    }

    addDouMcpTool(
        name = "getUserProfileBatch",
        description =
            "批量获取多个用户的资料。参数 uids：字符串数组（uid 或 secUid 均可）；" +
                "full 可选默认 false。返回 { ok, count, profiles:[...] }，单项失败时该元素为 {ok:false,error}",
    ) { request ->
        val uids =
            request.arguments.stringListArgOrNull("uids")
                ?: return@addDouMcpTool errorResult("缺少 uids 参数（字符串数组）")
        val full = request.arguments.boolArg("full", false)
        withContext(Dispatchers.IO) {
            toolCall {
                val ids = uids.filter { it.isNotBlank() }
                val fetched: List<String> =
                    if (ids.isEmpty()) {
                        emptyList()
                    } else {
                        val pool = java.util.concurrent.Executors.newFixedThreadPool(minOf(6, ids.size))
                        try {
                            pool.invokeAll(
                                ids.map { uid ->
                                    java.util.concurrent.Callable { ProfileBridge.getUserProfileJson(uid, full) }
                                },
                            ).map { it.get() }
                        } finally {
                            pool.shutdown()
                        }
                    }
                val arr = JSONArray()
                for (json in fetched) arr.put(JSONObject(json))
                JSONObject().put("ok", true).put("count", arr.length()).put("profiles", arr).toString()
            }
        }
    }

    addDouMcpTool(
        name = "getFollowing",
        description =
            "获取关注列表（分页，接口 /aweme/v1/user/following/list/）。" +
                "userId 或 secUid 二选一；count 宿主固定返回 30 条（末页不足 30）；" +
                "翻页：把上一页返回的 minTime 当作 maxTime 传入（maxTime 为排他时间上界），直到 hasMore=false。" +
                "每项返回 uid、secUid、nickname、uniqueId、followStatus、followerStatus（0 未关注 / 2 已关注）",
    ) { request ->
        val userId = request.arguments.stringArg("userId") ?: ""
        val secUid = request.arguments.stringArg("secUid") ?: ""
        val count = request.arguments.intArg("count", 20)
        val offset = request.arguments.intArg("offset", 0)
        val maxTime = request.arguments.stringArg("maxTime")?.toLongOrNull()
            ?: request.arguments.intArg("maxTime", 0).toLong()
        val minTime = request.arguments.stringArg("minTime")?.toLongOrNull()
            ?: request.arguments.intArg("minTime", 0).toLong()
        val filterType = request.arguments.intArg("relationFilterType", 0)
        withContext(Dispatchers.IO) {
            toolCall {
                RelationListBridge.followingJson(
                    userId,
                    secUid,
                    count,
                    offset,
                    maxTime,
                    minTime,
                    relationFilterType = filterType,
                )
            }
        }
    }

    addDouMcpTool(
        name = "getFollowers",
        description =
            "获取粉丝列表（分页，接口 /aweme/v1/user/follower/list/）。" +
                "userId 或 secUid 二选一；count（默认20，宿主固定返回 30 条/页）。" +
                "翻页：把上一页返回的 minTime 当作 maxTime 传入（maxTime 为排他时间上界），直到 hasMore=false。" +
                "offset 无效（宿主忽略），只用 maxTime 游标",
    ) { request ->
        val userId = request.arguments.stringArg("userId") ?: ""
        val secUid = request.arguments.stringArg("secUid") ?: ""
        val count = request.arguments.intArg("count", 20)
        val offset = request.arguments.intArg("offset", 0)
        val maxTime = request.arguments.stringArg("maxTime")?.toLongOrNull()
            ?: request.arguments.intArg("maxTime", 0).toLong()
        withContext(Dispatchers.IO) {
            toolCall { RelationListBridge.listJson(userId, secUid, count, offset, maxTime = maxTime) }
        }
    }

    addDouMcpTool(
        name = "getVisitors",
        description =
            "获取“谁看过我”的主页访客列表（接口 /aweme/v1/visitor/list/new|history/，无需打开访客页）。" +
                "只能返回已授权隐私的访客（服务端 filterText 说明）。" +
                "cursor（可选，默认0，填上一页返回的 nextCursor 翻页）、count（默认20）、" +
                "history（可选，false=新访客 /new/，true=历史访客 /history/）。" +
                "每项返回 uid、secUid、nickname、uniqueId、signature、gender、followerCount、awemeCount、" +
                "followStatus、followerStatus、ipLocation、avatar 等",
    ) { request ->
        val cursor = request.arguments.stringArg("cursor")?.toLongOrNull()
            ?: request.arguments.intArg("cursor", 0).toLong()
        val count = request.arguments.intArg("count", 20)
        val history = request.arguments.boolArg("history", false)
        withContext(Dispatchers.IO) {
            toolCall { VisitorListBridge.visitorsJson(cursor, count, history) }
        }
    }

    addDouMcpTool(
        name = "getVisibleList",
        description =
            "读取当前页面列表（粉丝列表、访客列表、信息流等）已加载的全部条目。" +
                "用法：先在手机上打开目标页面，再调用本工具；返回 items 数组，每项含该实体可读字段" +
                "（uid、secUid、nickname、remarkName、uniqueId、followStatus、followerStatus、identity_tags 等）。" +
                "limit 可选，默认 200",
    ) { request ->
        val limit = request.arguments.intArg("limit", 200)
        val all = request.arguments.boolArg("all", false)
        withContext(Dispatchers.IO) {
            toolCall { UiListBridge.dumpCurrentList(all, limit) }
        }
    }
}
