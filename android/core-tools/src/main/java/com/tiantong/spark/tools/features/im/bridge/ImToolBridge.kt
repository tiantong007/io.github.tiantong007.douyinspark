package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    fun getConversationsJson(
        limit: Int,
        withSpark: Boolean,
        keyword: String = "",
        isGroup: Boolean? = null,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val listModel =
            resolveConversationListModel()
                ?: return errorJson("会话列表模型获取失败（IM 未初始化或链路变动）")

        val conversations =
            ToolReflect.getter(listModel, "getAllConversationSync") as? List<*>
                ?: return errorJson("会话列表读取失败")

        val ownerUid = currentUid()
        val profileDeadline = System.currentTimeMillis() + PROFILE_BUDGET_MS
        val result = JSONArray()
        for (conv in conversations) {
            conv ?: continue
            if (result.length() >= limit) break

            if (isGroup != null) {
                val convIsGroup = conversationIsGroup(conv) ?: continue
                if (convIsGroup != isGroup) continue
            }
            runCatching { extractConversation(conv, ownerUid, withSpark, profileDeadline) }
                .getOrNull()
                ?.let { json ->
                    if (matchesConversation(json, keyword, isGroup)) result.put(json)
                }
        }

        return JSONObject()
            .put("ok", true)
            .put("total", conversations.size)
            .put("conversations", result)
            .toString()
    }

    internal fun resolveConversationListModel(): Any? =
        runCatching {
            val sdkClass = Class.forName(SDK_MANAGER, false, ToolHostRuntime.requireClassLoader())
            val instance = sdkClass.getDeclaredField("INSTANCE").get(null)!!
            val client = ToolReflect.getter(instance, "getImSdkClient") ?: return null
            val service = ToolReflect.getter(client, "getIIMSdkModelService") ?: return null
            ToolReflect.getter(service, "getConversationListModel")
        }.getOrNull()

    private fun extractConversation(
        conv: Any,
        ownerUid: String?,
        withSpark: Boolean,
        profileDeadline: Long,
    ): JSONObject {
        val json = JSONObject()
        json.put("conversationId", ToolReflect.getter(conv, "getConversationId")?.toString() ?: "")
        json.put("conversationShortId", readLong(conv, "getConversationShortId"))
        val type = (ToolReflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
        json.put("conversationType", type)
        val isGroup = (ToolReflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
        json.put("isGroup", isGroup)

        if (!isGroup) {
            val peer =
                (ToolReflect.getter(conv, "getMemberIds") as? List<*>)
                    ?.mapNotNull { it?.toString() }
                    ?.firstOrNull { it != ownerUid && it.isNotBlank() && it != "0" }
                    ?: ""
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

        ToolReflect.getter(conv, "getCoreInfo")?.let { coreInfo ->
            if (isGroup) {
                json.put("name", ToolReflect.getter(coreInfo, "getName")?.toString() ?: "")
            }
            if (!json.has("peerAvatar")) {
                (ToolReflect.getter(coreInfo, "getIcon") as? String)?.let { json.put("peerAvatar", it) }
            }
        }
        (ToolReflect.getter(conv, "getUnreadCount") as? Number)?.let { json.put("unreadCount", it.toInt()) }
        (ToolReflect.getter(conv, "getMuted") as? Boolean)?.let { json.put("muted", it) }
        (ToolReflect.getter(conv, "getStickTop") as? Boolean)?.let { json.put("stickTop", it) }

        (ToolReflect.getter(conv, "getLastMessageCreateTime") as? Number)?.takeIf { it.toLong() > 0 }?.let {
            json.put("lastMessageTime", formatTime(it.toLong() / 1000))
        }
        ToolReflect.getter(conv, "getLastHintMessage")?.let { hint ->
            val text = hint?.toString()?.takeIf { it.isNotEmpty() && it != "null" }
            if (text != null) json.put("lastMessage", text)
        }

        mapToJson(ToolReflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
        mapToJson(ToolReflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }

        if (withSpark) {
            extractSpark(conv)?.let { json.put("spark", it) }
        }
        return json
    }

    private fun extractSpark(conv: Any): JSONObject? {
        val coreInfo = ToolReflect.getter(conv, "getCoreInfo") ?: return null
        val ext = ToolReflect.getter(coreInfo, "getExt") as? Map<*, *> ?: return null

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
        when (val v = ToolReflect.getter(target, getter)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }

    private fun formatTime(seconds: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(seconds * 1000))

    private fun conversationIsGroup(conv: Any): Boolean? =
        runCatching {
            val type = (ToolReflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
            (ToolReflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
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

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
