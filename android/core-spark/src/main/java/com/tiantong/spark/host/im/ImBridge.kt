package com.tiantong.spark.host.im

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.host.account.AccountBridge
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object ImBridge {
    private const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"

    private const val EXT_KEY_SPARK = "a:consecutive_chat_data"

    private val EXT_KEYS_PET =
        listOf(
            "a:pet_elf_avatar",
            "a:pet_elf_parenting",
            "a:pet_v2_closeness",
            "a:pet_v2_deploy_status",
        )

    fun getConversationsJson(
        limit: Int,
        withSpark: Boolean,
        keyword: String = "",
        isGroup: Boolean? = null,
        resolveUsers: Boolean = true,
    ): String {
        if (AccountBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val listModel =
            resolveConversationListModel()
                ?: return errorJson("会话列表模型获取失败（IM 未初始化或链路变动）")
        val conversations =
            Reflect.getter(listModel, "getAllConversationSync") as? List<*>
                ?: return errorJson("会话列表读取失败")

        val ownerUid = currentUid()
        val users = if (resolveUsers) prefetchUsers(conversations, ownerUid, limit, isGroup) else emptyMap()

        val out = JSONArray()
        for (conv in conversations) {
            if (conv == null) continue
            if (out.length() >= limit) break
            if (isGroup != null) {
                val flag = conversationIsGroup(conv) ?: continue
                if (flag != isGroup) continue
            }
            val json = runCatching { extractConversation(conv, ownerUid, withSpark, users, resolveUsers) }.getOrNull()
            if (json != null && matchesConversation(json, keyword, isGroup)) out.put(json)
        }

        return JSONObject()
            .put("ok", true)
            .put("total", conversations.size)
            .put("conversations", out)
            .toString()
    }

    internal fun resolveConversationListModel(): Any? =
        runCatching {
            val sdk = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
            val singleton = sdk.getDeclaredField("INSTANCE").get(null)!!
            val client = Reflect.getter(singleton, "getImSdkClient") ?: return null
            val service = Reflect.getter(client, "getIIMSdkModelService") ?: return null
            Reflect.getter(service, "getConversationListModel")
        }.getOrNull()

    private fun peerUidOf(
        memberIds: List<String>,
        ownerUid: String?,
    ): String = memberIds.firstOrNull { it != ownerUid && it.isNotBlank() && it != "0" } ?: ""

    private fun memberIdsOf(conv: Any): List<String> =
        (Reflect.getter(conv, "getMemberIds") as? List<*>)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

    private fun prefetchUsers(
        conversations: List<*>,
        ownerUid: String?,
        limit: Int,
        isGroup: Boolean?,
    ): Map<String, ImUserBridge.Info?> {
        if (isGroup == true) return emptyMap()
        val peers = LinkedHashSet<String>()
        var counted = 0
        for (conv in conversations) {
            if (conv == null) continue
            if (counted >= limit) break
            val group = conversationIsGroup(conv) ?: continue
            if (group) continue
            if (isGroup != null && group != isGroup) continue
            val peer = peerUidOf(memberIdsOf(conv), ownerUid)
            if (peer.isNotEmpty()) peers.add(peer)
            counted++
        }
        return if (peers.isEmpty()) emptyMap() else ImUserBridge.prefetch(peers)
    }

    private fun extractConversation(
        conv: Any,
        ownerUid: String?,
        withSpark: Boolean,
        users: Map<String, ImUserBridge.Info?> = emptyMap(),
        lookupUser: Boolean = true,
    ): JSONObject {
        val json = JSONObject()
        json.put("conversationId", Reflect.getter(conv, "getConversationId")?.toString() ?: "")
        json.put("conversationShortId", readLong(conv, "getConversationShortId"))
        val type = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
        json.put("conversationType", type)
        val isGroup = (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
        json.put("isGroup", isGroup)

        if (!isGroup) {
            val memberIds = memberIdsOf(conv)
            val peer = peerUidOf(memberIds, ownerUid)
            json.put("peerUid", peer)
            if (peer.isEmpty() && memberIds.isNotEmpty() && memberIds.all { it == ownerUid }) {
                json.put("name", "我自己")
            }
        }

        applyCoreInfo(conv, json)
        if (!isGroup && lookupUser) applyUser(json, users)
        applyFlags(conv, json)
        applyLastMessage(conv, json)

        mapToJson(Reflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
        mapToJson(Reflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }

        if (withSpark) {
            extractSpark(conv)?.let { json.put("spark", it) }
        }
        return json
    }

    private fun applyCoreInfo(
        conv: Any,
        json: JSONObject,
    ) {
        val coreInfo = Reflect.getter(conv, "getCoreInfo") ?: return
        (Reflect.getter(coreInfo, "getName") as? String)?.takeIf { it.isNotEmpty() }?.let { json.put("name", it) }
        if (!json.has("peerAvatar")) {
            (Reflect.getter(coreInfo, "getIcon") as? String)?.let { json.put("peerAvatar", it) }
        }
    }

    private fun applyUser(
        json: JSONObject,
        users: Map<String, ImUserBridge.Info?>,
    ) {
        val peer = json.optString("peerUid").takeIf { it.isNotBlank() } ?: return
        val info = (if (users.containsKey(peer)) users[peer] else ImUserBridge.resolve(peer)) ?: return
        if (info.nickname.isNotBlank()) json.put("name", info.nickname)
        if (info.remark.isNotBlank()) json.put("remarkName", info.remark)
        if (info.avatar.isNotBlank()) json.put("peerAvatar", info.avatar)
    }

    private fun applyFlags(
        conv: Any,
        json: JSONObject,
    ) {
        (Reflect.getter(conv, "getUnreadCount") as? Number)?.let { json.put("unreadCount", it.toInt()) }
        (Reflect.getter(conv, "getMuted") as? Boolean)?.let { json.put("muted", it) }
        (Reflect.getter(conv, "getStickTop") as? Boolean)?.let { json.put("stickTop", it) }
    }

    private fun applyLastMessage(
        conv: Any,
        json: JSONObject,
    ) {
        (Reflect.getter(conv, "getLastMessageCreateTime") as? Number)?.takeIf { it.toLong() > 0 }?.let {
            json.put("lastMessageTime", formatTime(it.toLong() / 1000))
        }
        Reflect.getter(conv, "getLastHintMessage")?.let { hint ->
            val text = hint?.toString()?.takeIf { it.isNotEmpty() && it != "null" }
            if (text != null) json.put("lastMessage", text)
        }
    }

    private fun extractSpark(conv: Any): JSONObject? {
        val coreInfo = Reflect.getter(conv, "getCoreInfo") ?: return null
        val ext = Reflect.getter(coreInfo, "getExt") as? Map<*, *> ?: return null

        val hasPetElf = EXT_KEYS_PET.any { ext[it]?.toString()?.isNotBlank() == true }
        val raw = ext[EXT_KEY_SPARK]?.toString()
        if (raw.isNullOrBlank()) {
            return if (!hasPetElf) null else JSONObject().put("hasSpark", false).put("petElf", true)
        }

        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val out = JSONObject()
        out.put("petElf", hasPetElf)
        out.put("relationType", root.optJSONObject("consecutive_relation_info")?.optString("type") ?: "")
        out.put("raw", raw)

        val nowSec = System.currentTimeMillis() / 1000
        val expireTime = root.optLong("expire_time")

        val segment = root.optJSONArray("flame_infos")?.let { segmentAt(it, nowSec) }
        if (segment == null) {
            out.put("hasSpark", false)
            out.put("state", -1)
            out.put("days", 0)
            out.put("flameText", "")
            out.put("expireText", "")
            root.optJSONArray("biz_flame_infos")?.optJSONObject(0)?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                out.put("stateText", it)
            }
            out.put("expireTime", expireTime)
            out.put("needsRenewal", false)
            return out
        }

        val state = segment.optInt("state", -1)
        val primaryText = segment.optString("text")
        out.put("hasSpark", state >= 1)
        out.put("state", state)
        out.put("days", segment.optInt("real_days").takeIf { it > 0 } ?: segment.optInt("days"))
        out.put("stateText", primaryText.ifBlank { segment.optString("simplify_text") })
        out.put("level", segment.optString("level"))
        out.put("start", segment.optLong("start"))
        out.put("end", segment.optLong("end"))
        out.put("recoverDays", segment.optInt("recover_days"))
        out.put("recoverNeedDays", segment.optInt("recover_need_days", root.optInt("can_recover_days")))
        out.put("flameText", primaryText)
        out.put("expireText", if (primaryText.contains("消失")) primaryText else "")
        out.put("expireTime", expireTime)
        out.put("needsRenewal", state == 2 || state == 3)
        return out
    }

    private fun segmentAt(
        segments: JSONArray,
        nowSec: Long,
    ): JSONObject? {
        var i = 0
        while (i < segments.length()) {
            val segment = segments.optJSONObject(i)
            if (segment != null && segment.optLong("start") <= nowSec && nowSec < segment.optLong("end")) {
                return segment
            }
            i++
        }
        return null
    }

    private fun mapToJson(map: Any?): JSONObject? {
        val source = map as? Map<*, *> ?: return null
        val json = JSONObject()
        for ((k, v) in source) {
            if (k == null) continue
            json.put(k.toString(), v?.toString() ?: "")
        }
        return json.takeIf { it.length() > 0 }
    }

    private fun currentUid(): String? = runCatching { AccountBridge.getCurrentUserId() }.getOrNull()

    private fun readLong(
        target: Any,
        getter: String,
    ): Long =
        when (val v = Reflect.getter(target, getter)) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }

    private fun formatTime(seconds: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(seconds * 1000))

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
        val haystack =
            buildString {
                append(json.optString("name")).append(' ')
                append(json.optString("remarkName")).append(' ')
                append(json.optString("conversationId"))
            }
        return haystack.contains(keyword, ignoreCase = true)
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}

private object ImUserBridge {
    private const val REPO = "com.ss.android.ugc.aweme.im.sdk.core.IMUserRepository"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.service.model.IMUser"
    private const val FUNCTION1 = "kotlin.jvm.functions.Function1"

    private const val UID_FIELD = "LIZ"
    private const val SCENE = "CACHE_DB_NET"
    private const val CALLBACK_TIMEOUT_SEC = 3L
    private const val USER_LOOKUP_TIMEOUT_MS = 6_000L
    private const val MAX_CACHE = 128

    private val AVATAR_GETTERS =
        listOf("getDisplayAvatar", "getAvatarThumb", "getAvatar", "getAvatarPreview", "getLocalAvatar")

    class Info(
        val nickname: String,
        val remark: String,
        val avatar: String,
    )

    private val userPool =
        java.util.concurrent.Executors.newFixedThreadPool(6) { runnable ->
            Thread(runnable, "spark-user").apply { isDaemon = true }
        }

    private val cache =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Info>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Info>): Boolean = size > MAX_CACHE
            },
        )

    private class Handles(
        val repositories: List<Any>,
        val fetchers: List<Method>,
        val requestClass: Class<*>,
        val uidFields: List<Field>,
        val sceneField: Field?,
        val getUid: Method?,
    )

    @Volatile
    private var handles: Handles? = null

    @Volatile
    private var broken = false

    fun resolve(uid: String): Info? {
        if (uid.isBlank()) return null
        cache[uid]?.let { return it }
        val h = handles() ?: return null
        for (field in h.uidFields) {
            val found = fetch(h, uid, field)
            if (found != null) {
                cache[uid] = found
                return found
            }
        }
        return null
    }

    fun prefetch(uids: Collection<String>): Map<String, Info?> {
        if (uids.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Info?>(uids.size)
        try {
            val futures = uids.map { uid -> uid to userPool.submit<Info?> { resolve(uid) } }
            for ((uid, future) in futures) {
                result[uid] = runCatching { future.get(USER_LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
            }
        } catch (t: Throwable) {
            ModLog.w("对方资料并发查询失败", t)
        }
        return result
    }

    private fun fetch(
        h: Handles,
        uid: String,
        uidField: Field,
    ): Info? {
        for (fetcher in h.fetchers) {
            for (repository in h.repositories) {
                val request =
                    runCatching {
                        h.requestClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                    }.getOrNull() ?: continue
                runCatching { uidField.set(request, uid) }
                h.sceneField?.let { field ->
                    field.type.enumConstants?.firstOrNull { (it as Enum<*>).name == SCENE }?.let { scene ->
                        runCatching { field.set(request, scene) }
                    }
                }
                val user = call(fetcher, repository, request) ?: continue
                val gotUid = h.getUid?.let { runCatching { it.invoke(user) as? String }.getOrNull() }
                if (!gotUid.isNullOrBlank() && gotUid != uid) continue
                val nickname = Reflect.getter(user, "getNickname") as? String ?: ""
                val remark = Reflect.getter(user, "getRemarkName") as? String ?: ""
                val avatar = avatarOf(user)
                if (nickname.isBlank() && remark.isBlank() && avatar.isBlank()) continue
                return Info(nickname, remark, avatar)
            }
        }
        return null
    }

    private fun call(
        fetcher: Method,
        repository: Any,
        request: Any,
    ): Any? {
        val function1 =
            runCatching { HostRuntime.requireClassLoader().loadClass(FUNCTION1) }.getOrNull() ?: return null
        val latch = CountDownLatch(1)
        val slot = arrayOfNulls<Any>(1)
        val callback =
            Proxy.newProxyInstance(function1.classLoader, arrayOf(function1)) { _, method, args ->
                if (method.name == "invoke") {
                    slot[0] = args?.firstOrNull { it != null }
                    latch.countDown()
                }
                null
            }
        runCatching { fetcher.invoke(repository, request, callback) }.getOrNull()?.let { return it }
        if (!latch.await(CALLBACK_TIMEOUT_SEC, TimeUnit.SECONDS)) return null
        return slot[0]
    }

    private fun avatarOf(user: Any): String {
        for (name in AVATAR_GETTERS) {
            val value = Reflect.getter(user, name) ?: continue
            if (value is String) {
                firstUrl(value).takeIf { it.isNotEmpty() }?.let { return it }
                continue
            }
            val urls =
                (Reflect.field(value, "urlList") as? List<*>)
                    ?: (Reflect.getter(value, "getUrlList") as? List<*>)
            urls?.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun firstUrl(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        if (raw.startsWith("http")) return raw
        return Regex("""https?://[^"'\s,\]}]+""").find(raw)?.value.orEmpty()
    }

    private fun handles(): Handles? {
        handles?.let { return it }
        if (broken) return null
        synchronized(this) {
            handles?.let { return it }
            if (broken) return null
            val built = runCatching { build() }.getOrNull()
            if (built == null) {
                broken = true
                return null
            }
            handles = built
            return built
        }
    }

    private fun build(): Handles {
        val classLoader = HostRuntime.requireClassLoader()
        val repoClass = Class.forName(REPO, false, classLoader)
        val repositories =
            buildList {
                runCatching { repoClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null) }
                    .getOrNull()?.let { add(it) }
                runCatching { repoClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }
                    .getOrNull()?.let { add(it) }
            }
        if (repositories.isEmpty()) error("IMUserRepository 实例获取失败")

        val userClass = Class.forName(IM_USER, false, classLoader)
        val fetchers =
            repoClass.declaredMethods.filter {
                it.returnType.name == IM_USER && it.parameterCount == 2 && it.parameterTypes[1].name == FUNCTION1
            }
        if (fetchers.isEmpty()) error("IMUserRepository 未找到 (请求, 回调) 形式的查询方法")
        val requestClass = fetchers.first().parameterTypes[0]

        val fields = Reflect.fieldsOf(requestClass).values.toList()
        val uidFields = fields.filter { it.type == String::class.java }.sortedBy { if (it.name == UID_FIELD) 0 else 1 }
        if (uidFields.isEmpty()) error("请求参数没有 String 字段")
        val sceneField =
            fields.firstOrNull { field ->
                field.type.isEnum && field.type.enumConstants?.any { (it as Enum<*>).name == SCENE } == true
            }

        return Handles(
            repositories = repositories,
            fetchers = fetchers,
            requestClass = requestClass,
            uidFields = uidFields,
            sceneField = sceneField,
            getUid = runCatching { userClass.getMethod("getUid") }.getOrNull(),
        )
    }
}
