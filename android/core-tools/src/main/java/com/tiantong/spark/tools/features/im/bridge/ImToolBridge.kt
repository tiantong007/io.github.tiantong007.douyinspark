package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.core.Time
import com.tiantong.spark.core.Json
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.host.im.ImBridge
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.core.parallelMap
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject

object ImToolBridge {
    private const val PROFILE_BUDGET_MS = 15_000L
    private const val PREFETCH_TIMEOUT_MS = 8_000L

    fun getConversationsJson(
        limit: Int,
        withSpark: Boolean,
        keyword: String = "",
        isGroup: Boolean? = null,
        sparkOnly: Boolean = false,
        sparkState: Int? = null,
    ): String {
        if (!AccountToolBridge.isLoggedIn()) return Json.err("未登录")

        val listModel =
            resolveConversationListModel()
                ?: return Json.err("会话列表模型获取失败（IM 未初始化或链路变动）")

        val conversations =
            Reflect.getter(listModel, "getAllConversationSync") as? List<*>
                ?: return Json.err("会话列表读取失败")

        val ownerUid = currentUid()
        val entries = conversations.map { conv -> conv?.let { ImBridge.describe(it, ownerUid, isGroup) } }
        val peers = entries.take(limit).mapNotNull { it?.peer?.takeIf(String::isNotEmpty) }.distinct()
        if (peers.size > 1) {
            parallelMap(peers, maxThreads = 6, timeoutMs = PREFETCH_TIMEOUT_MS) { uid ->
                ImUserToolBridge.resolve(uid)
            }
        }
        val profileDeadline = System.currentTimeMillis() + PROFILE_BUDGET_MS
        val wantSpark = withSpark || sparkOnly || sparkState != null
        val result = JSONArray()
        var matched = 0
        var failed = 0
        for (entry in entries) {
            entry ?: continue
            runCatching { extractConversation(entry, wantSpark, profileDeadline) }
                .onFailure { failed++; ModLog.w("会话解析失败", it) }
                .getOrNull()
                ?.let { json ->
                    if (!ImBridge.matches(json, keyword, isGroup)) return@let
                    if (!matchesSpark(json, sparkOnly, sparkState)) return@let
                    matched++
                    if (result.length() < limit) result.put(json)
                }
        }

        return JSONObject()
            .put("ok", true)
            .put("total", conversations.size)
            .put("matched", matched)
            .put("failed", failed)
            .put("returned", result.length())
            .put("conversations", result)
            .toString()
    }

    private fun matchesSpark(
        json: JSONObject,
        sparkOnly: Boolean,
        sparkState: Int?,
    ): Boolean {
        if (!sparkOnly && sparkState == null) return true
        val spark = json.optJSONObject("spark") ?: return false
        if (sparkOnly && !spark.optBoolean("hasSpark")) return false
        if (sparkState != null && spark.optInt("state", Int.MIN_VALUE) != sparkState) return false
        return true
    }

    internal fun resolveConversationListModel(): Any? = ImBridge.sdkFeed()

    private fun extractConversation(
        entry: ImBridge.ConversationInfo,
        withSpark: Boolean,
        profileDeadline: Long,
    ): JSONObject {
        val conv = entry.conversation
        val json = JSONObject()
        json.put("conversationId", Reflect.getter(conv, "getConversationId")?.toString() ?: "")
        json.put("conversationShortId", ImBridge.asLong(conv, "getConversationShortId"))
        json.put("conversationType", entry.type)
        val isGroup = entry.group
        json.put("isGroup", isGroup)

        if (!isGroup) {
            val peer = entry.peer
            json.put("peerUid", peer)
            peer.takeIf { it.isNotEmpty() }?.let { uid ->
                if (System.currentTimeMillis() < profileDeadline) {
                    ImUserToolBridge.resolve(uid)?.let { user ->
                        json.put("name", user.optString("nickname"))
                        (user.optString("remarkName")).takeIf { it.isNotEmpty() }?.let { json.put("remarkName", it) }
                        (user.optString("secUid")).takeIf { it.isNotEmpty() }?.let { json.put("peerSecUid", it) }
                        (user.optString("avatarUrl")).takeIf { it.isNotEmpty() }?.let { json.put("peerAvatar", it) }
                    }
                }
            }
        }

        val core = Reflect.getter(conv, "getCoreInfo")
        core?.let { coreInfo ->
            if (isGroup) {
                val coreName = Reflect.getter(coreInfo, "getName")?.toString().orEmpty()
                val groupName =
                    coreName.ifBlank {
                        val ext = Reflect.getter(coreInfo, "getExt") as? Map<*, *>
                        ext?.let { map ->
                            listOf("a:s_group_name", "group_name", "name")
                                .firstNotNullOfOrNull { key -> map[key]?.toString()?.takeIf { it.isNotBlank() } }
                        }.orEmpty()
                    }
                json.put("name", groupName)
            }
            if (!json.has("peerAvatar")) {
                (Reflect.getter(coreInfo, "getIcon") as? String)?.let { json.put("peerAvatar", it) }
            }
        }
        (Reflect.getter(conv, "getUnreadCount") as? Number)?.let { json.put("unreadCount", it.toInt()) }
        (Reflect.getter(conv, "getMuted") as? Boolean)?.let { json.put("muted", it) }
        (Reflect.getter(conv, "getStickTop") as? Boolean)?.let { json.put("stickTop", it) }

        (Reflect.getter(conv, "getLastMessageCreateTime") as? Number)?.takeIf { it.toLong() > 0 }?.let {
            json.put("lastMessageTime", Time.fmt(it.toLong() / 1000))
        }
        Reflect.getter(conv, "getLastHintMessage")?.let { hint ->
            val text = hint?.toString()?.takeIf { it.isNotEmpty() && it != "null" }
            if (text != null) json.put("lastMessage", text)
        }

        ImBridge.mapToJson(Reflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
        ImBridge.mapToJson(Reflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }

        if (withSpark) {
            ImBridge.sparkInfo(core, tool = true)?.let { json.put("spark", it) }
        }
        return json
    }

    private fun currentUid(): String? =
        runCatching {
            AccountToolBridge.getCurrentUserId()
        }.getOrNull()
}
