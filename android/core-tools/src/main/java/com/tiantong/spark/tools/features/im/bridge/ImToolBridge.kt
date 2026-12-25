package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.core.Time
import com.tiantong.spark.core.Json
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.core.parallelMap
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject

object ImToolBridge {
    private const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"

    private const val EXT_KEY_SPARK = "a:consecutive_chat_data"
    private val EXT_KEYS_PET =
        listOf(
            "a:pet_elf_avatar",
            "a:pet_elf_parenting",
            "a:pet_v2_closeness",
            "a:pet_v2_deploy_status",
        )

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
        val peerCache = prefetchPeerProfiles(conversations, ownerUid, isGroup, limit)
        val profileDeadline = System.currentTimeMillis() + PROFILE_BUDGET_MS
        val wantSpark = withSpark || sparkOnly || sparkState != null
        val result = JSONArray()
        var matched = 0
        var failed = 0
        for (conv in conversations) {
            conv ?: continue
            val convIsGroup = conversationIsGroup(conv) ?: continue
            if (isGroup != null && convIsGroup != isGroup) continue
            val peer = peerCache[conv] ?: if (convIsGroup) "" else peerUidOf(conv, ownerUid)
            runCatching { extractConversation(conv, ownerUid, wantSpark, profileDeadline, convIsGroup, peer) }
                .onFailure { failed++; ModLog.w("会话解析失败", it) }
                .getOrNull()
                ?.let { json ->
                    if (!matchesConversation(json, keyword, isGroup)) return@let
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

    private fun prefetchPeerProfiles(
        conversations: List<*>,
        ownerUid: String?,
        isGroupFilter: Boolean?,
        limit: Int,
    ): Map<Any, String> {
        val peers = java.util.LinkedHashSet<String>()
        val peerOf = java.util.IdentityHashMap<Any, String>()
        for (conv in conversations.take(limit)) {
            conv ?: continue
            val convIsGroup = conversationIsGroup(conv) ?: continue
            if (isGroupFilter != null && convIsGroup != isGroupFilter) continue
            if (convIsGroup) continue
            val peer = peerUidOf(conv, ownerUid)
            if (peer.isEmpty()) continue
            peers += peer
            peerOf[conv] = peer
        }
        if (peers.size <= 1) return peerOf
        parallelMap(peers.toList(), maxThreads = 6, timeoutMs = PREFETCH_TIMEOUT_MS) { uid ->
            ImUserToolBridge.resolve(uid)
        }
        return peerOf
    }

    private fun peerUidOf(conv: Any, ownerUid: String?): String =
        (Reflect.getter(conv, "getMemberIds") as? List<*>)
            ?.mapNotNull { it?.toString() }
            ?.firstOrNull { it != ownerUid && it.isNotBlank() && it != "0" }
            ?: ""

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

    internal fun resolveConversationListModel(): Any? =
        runCatching {
            val sdkClass = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
            val instance = sdkClass.getDeclaredField("INSTANCE").get(null)!!
            val client = Reflect.getter(instance, "getImSdkClient") ?: return null
            val service = Reflect.getter(client, "getIIMSdkModelService") ?: return null
            Reflect.getter(service, "getConversationListModel")
        }.getOrNull()

    private fun extractConversation(
        conv: Any,
        ownerUid: String?,
        withSpark: Boolean,
        profileDeadline: Long,
        preIsGroup: Boolean? = null,
        prePeer: String? = null,
    ): JSONObject {
        val json = JSONObject()
        json.put("conversationId", Reflect.getter(conv, "getConversationId")?.toString() ?: "")
        json.put("conversationShortId", readLong(conv, "getConversationShortId"))
        val type = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
        json.put("conversationType", type)
        val isGroup = preIsGroup ?: (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
        json.put("isGroup", isGroup)

        if (!isGroup) {
            val peer = prePeer ?: peerUidOf(conv, ownerUid)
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

        Reflect.getter(conv, "getCoreInfo")?.let { coreInfo ->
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

        mapToJson(Reflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
        mapToJson(Reflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }

        if (withSpark) {
            extractSparkInfo(conv)?.let { json.put("spark", it) }
        }
        return json
    }

    private fun extractSparkInfo(conv: Any): JSONObject? {
        val coreInfo = Reflect.getter(conv, "getCoreInfo") ?: return null
        val ext = Reflect.getter(coreInfo, "getExt") as? Map<*, *> ?: return null

        val hasPetElf = EXT_KEYS_PET.any { ext[it]?.toString()?.isNotBlank() == true }
        val raw = ext[EXT_KEY_SPARK]?.toString()
        if (raw.isNullOrBlank()) {

            if (!hasPetElf) return null
            return JSONObject().put("hasSpark", false).put("petElf", true)
        }

        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val out = JSONObject()
        out.put("petElf", hasPetElf)
        out.put("relationType", root.optJSONObject("consecutive_relation_info")?.optString("type") ?: "")

        val flames = root.optJSONArray("flame_infos")
        val guideFlames = root.optJSONArray("biz_flame_infos")
        val infos =
            when {
                flames != null && flames.length() > 0 -> flames

                guideFlames != null && guideFlames.length() > 0 -> guideFlames

                else -> null
            }
        if (infos == null) {
            out.put("hasSpark", false)
            return out
        }
        val nowSec = System.currentTimeMillis() / 1000
        var current: JSONObject? = null
        if (flames != null) {
            for (i in 0 until flames.length()) {
                val fi = flames.optJSONObject(i) ?: continue
                if (fi.optLong("start") <= nowSec && nowSec < fi.optLong("end")) {
                    current = fi
                    break
                }
            }
        }
        if (current == null) {

            out.put("hasSpark", false)
            out.put("state", -1)
            out.put("days", 0)
            out.put("needsRenewal", false)
            out.put("stateText", guideFlames?.optJSONObject(0)?.optString("text").orEmpty())
            out.put("flameText", "")
            out.put("expireText", "")
            return out
        }
        val state = current.optInt("state", -1)
        val realDays = current.optInt("real_days")
        val primary = current.optString("text")
        out.put("hasSpark", state >= 1)
        out.put("days", if (realDays > 0) realDays else current.optInt("days"))
        out.put("state", state)
        out.put("stateText", primary.ifBlank { current.optString("simplify_text") })
        out.put("flameText", primary)
        out.put("expireText", if (primary.contains("消失")) primary else "")
        out.put("level", current.optString("level"))
        out.put("recoverDays", current.optInt("recover_days"))
        out.put("recoverNeedDays", current.optInt("recover_need_days", root.optInt("can_recover_days")))
        out.put("needsRenewal", state == 2 || state == 3)

        root.optJSONArray("effect_list")?.optJSONObject(0)?.let { effect ->
            out.put("effectKind", effect.optString("kind"))
        }
        return out
    }

    private fun mapToJson(map: Any?): JSONObject? {
        val source = map as? Map<*, *> ?: return null
        val json = JSONObject()
        for ((k, v) in source) {
            k ?: continue
            json.put(k.toString(), v?.toString() ?: "")
        }
        return json.takeIf { it.length() > 0 }
    }

    private fun currentUid(): String? =
        runCatching {
            AccountToolBridge.getCurrentUserId()
        }.getOrNull()

    private fun readLong(
        target: Any,
        getter: String,
    ): Long =
        when (val v = Reflect.getter(target, getter)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }


    private fun conversationIsGroup(conv: Any): Boolean? =
        runCatching {
            val type = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
            (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
        }.getOrNull()

    private fun matchesConversation(
        json: JSONObject,
        keyword: String,
        isGroup: Boolean?,
    ): Boolean {
        if (isGroup != null && json.optBoolean("isGroup") != isGroup) return false
        if (keyword.isEmpty()) return true
        val text =
            buildString {
                append(json.optString("name")).append(' ')
                append(json.optString("remarkName")).append(' ')
                append(json.optString("conversationId"))
            }
        return text.contains(keyword, ignoreCase = true)
    }

}
