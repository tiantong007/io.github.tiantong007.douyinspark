package com.tiantong.spark.tools.features.account.tool

import com.tiantong.spark.tools.core.addDouMcpTool
import com.tiantong.spark.tools.core.boolArg
import com.tiantong.spark.tools.core.errorResult
import com.tiantong.spark.tools.core.intArg
import com.tiantong.spark.tools.core.stringArg
import com.tiantong.spark.tools.core.toolCall
import com.tiantong.spark.tools.core.UiListBridge
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.account.bridge.ProfileBridge
import com.tiantong.spark.tools.features.account.bridge.RelationListBridge
import io.modelcontextprotocol.kotlin.sdk.server.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
            "获取任意用户的资料（昵称、头像、粉丝数、简介等）。" +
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
        name = "getFollowing",
        description =
            "获取指定账号的关注列表（分页）。userId 或 secUid 二选一（自己的 uid 可用 getUserAccounts 取）；" +
                "count（可选，默认 20）、offset（可选，默认 0）。每项返回 uid、secUid、nickname、uniqueId、followStatus、followerStatus",
    ) { request ->
        val userId = request.arguments.stringArg("userId") ?: ""
        val secUid = request.arguments.stringArg("secUid") ?: ""
        val count = request.arguments.intArg("count", 20)
        val offset = request.arguments.intArg("offset", 0)
        val p5 = request.arguments.intArg("p5", 0)
        val p6 = request.arguments.intArg("p6", 0)
        val p7 = request.arguments.intArg("p7", 0)
        withContext(Dispatchers.IO) {
            toolCall { RelationListBridge.listJson(userId, secUid, count, offset, p5, p6, p7) }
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
