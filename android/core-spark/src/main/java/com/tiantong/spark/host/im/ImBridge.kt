package com.tiantong.spark.host.im

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.Json
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.core.Time
import com.tiantong.spark.host.account.AccountBridge
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private val URL_RE = Regex("""https?://[^"'\\s,\\]}]+""")

object ImBridge {
    private const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"
    private const val SPARK_KEY = "a:consecutive_chat_data"
    private val PET_KEYS =
        arrayOf(
            "a:pet_elf_avatar",
            "a:pet_v2_closeness",
            "a:pet_v2_deploy_status",
        )

    fun getConversationsJson(
        owner: String,
        withSpark: Boolean,
        keyword: String = "",
        isGroup: Boolean? = null,
        resolveUsers: Boolean = true,
    ): String = readConversations(owner, withSpark, keyword, isGroup, resolveUsers).toString()

    internal fun readConversations(
        owner: String,
        withSpark: Boolean,
        keyword: String = "",
        isGroup: Boolean? = null,
        resolveUsers: Boolean = true,
        sampleOnly: Boolean = false,
    ): JSONObject {
        val selfUid = AccountBridge.getCurrentUserId()
        if (selfUid != owner || owner.isBlank()) return JSONObject(Json.err("账号已变化"))

        val feed = sdkFeed() ?: return JSONObject(Json.err("会话列表模型获取失败（IM 未初始化或链路变动）"))
        val list =
            (Reflect.getter(feed, "getAllConversationSync") as? List<*>)?.toList()
                ?: return JSONObject(Json.err("会话列表读取失败"))

        val rows = JSONArray()
        val seen = HashSet<String>()
        if (sampleOnly) {
            for (conv in list) {
                if (conv == null) continue
                runCatching {
                    val id = Reflect.getter(conv, "getConversationId")?.toString().orEmpty()
                    if (id.isNotBlank() && seen.add(id)) {
                        val core = Reflect.getter(conv, "getCoreInfo")
                        rows.put(JSONObject().put("conversationId", id).put("spark", sparkInfo(core, sample = true)))
                    }
                }
            }
        } else {
            val entries = list.mapNotNull { it?.let { conv -> describe(conv, selfUid, isGroup) } }
            val profiles = if (resolveUsers) {
                UserProfiles.preload(entries.mapNotNull { it.peer.takeIf(String::isNotEmpty) }.toSet(), owner)
            } else UserProfiles.empty()
            val mapper = ConversationMapper(withSpark, profiles, resolveUsers)
            for (entry in entries) {
                val row = runCatching { mapper.map(entry) }.getOrNull() ?: continue
                val id = row.optString("conversationId")
                if (id.isNotBlank() && seen.add(id) && matches(row, keyword, isGroup)) rows.put(row)
            }
        }

        if (AccountBridge.getCurrentUserId() != owner) return JSONObject(Json.err("账号已变化"))
        return JSONObject()
            .put("ok", true)
            .put("total", list.size)
            .put("conversations", rows)
    }

    fun sdkFeed(): Any? =
        runCatching {
            val sdk = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
            val instance = sdk.getDeclaredField("INSTANCE").get(null)!!
            val client = Reflect.getter(instance, "getImSdkClient") ?: return null
            val service = Reflect.getter(client, "getIIMSdkModelService") ?: return null
            Reflect.getter(service, "getConversationListModel")
        }.getOrNull()

    data class ConversationInfo(
        val conversation: Any, val type: Int, val group: Boolean, val peer: String, val selfOnly: Boolean,
    )

    fun describe(conv: Any, selfUid: String?, filter: Boolean?): ConversationInfo? = runCatching {
        val type = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
        val group = (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (type == 2)
        if (filter != null && filter != group) return null
        val ids = if (group) emptyList() else memberIds(conv)
        ConversationInfo(conv, type, group, peerAmong(ids, selfUid), ids.isNotEmpty() && ids.all { it == selfUid })
    }.getOrNull()

    fun matches(
        row: JSONObject,
        keyword: String,
        isGroup: Boolean?,
    ): Boolean {
        if (isGroup != null && row.optBoolean("isGroup") != isGroup) return false
        if (keyword.isEmpty()) return true
        val haystack =
            buildString {
                append(row.optString("name")).append(' ')
                append(row.optString("remarkName")).append(' ')
                append(row.optString("conversationId"))
            }
        return haystack.contains(keyword, ignoreCase = true)
    }

    private fun memberIds(conv: Any): List<String> =
        (Reflect.getter(conv, "getMemberIds") as? List<*>)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

    private fun peerAmong(members: List<String>, selfUid: String?): String =
        members.firstOrNull { it != selfUid && it.isNotBlank() && it != "0" } ?: ""

    fun asLong(
        target: Any,
        getter: String,
    ): Long =
        when (val value = Reflect.getter(target, getter)) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: 0L
            else -> 0L
        }

    fun mapToJson(raw: Any?): JSONObject? {
        val map = raw as? Map<*, *> ?: return null
        val json = JSONObject()
        for ((k, v) in map) {
            if (k == null) continue
            json.put(k.toString(), v?.toString() ?: "")
        }
        return json.takeIf { it.length() > 0 }
    }

    private class ConversationMapper(
        private val withSpark: Boolean,
        private val profiles: Map<String, UserProfiles.Profile?>,
        private val lookupUser: Boolean,
    ) {
        fun map(entry: ConversationInfo): JSONObject {
            val conv = entry.conversation
            val json = JSONObject()
            json.put("conversationId", Reflect.getter(conv, "getConversationId")?.toString() ?: "")
            json.put("conversationShortId", asLong(conv, "getConversationShortId"))
            json.put("conversationType", entry.type)
            val group = entry.group
            json.put("isGroup", group)
            if (!group) {
                json.put("peerUid", entry.peer)
                if (entry.selfOnly) json.put("name", "我自己")
            }
            val core = Reflect.getter(conv, "getCoreInfo")
            if (core != null) fillName(core, json)
            if (!group && lookupUser) fillProfile(json)
            fillCounters(conv, json)
            fillPreview(conv, json)
            mapToJson(Reflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
            mapToJson(Reflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }
            if (withSpark) {
                val spark = sparkInfo(core)
                json.put("sparkKnown", spark != null)
                if (spark != null) json.put("spark", spark)
            }
            return json
        }

        private fun fillName(core: Any, json: JSONObject) {
            (Reflect.getter(core, "getName") as? String)?.takeIf { it.isNotEmpty() }?.let { json.put("name", it) }
            if (!json.has("peerAvatar")) {
                (Reflect.getter(core, "getIcon") as? String)?.let { json.put("peerAvatar", it) }
            }
        }

        private fun fillProfile(json: JSONObject) {
            val peer = json.optString("peerUid").takeIf { it.isNotBlank() } ?: return
            val profile = profiles[peer] ?: return
            if (profile.nickname.isNotBlank()) json.put("name", profile.nickname)
            if (profile.remark.isNotBlank()) json.put("remarkName", profile.remark)
            if (profile.avatar.isNotBlank()) json.put("peerAvatar", profile.avatar)
        }

        private fun fillCounters(conv: Any, json: JSONObject) {
            (Reflect.getter(conv, "getUnreadCount") as? Number)?.let { json.put("unreadCount", it.toInt()) }
            (Reflect.getter(conv, "getMuted") as? Boolean)?.let { json.put("muted", it) }
            (Reflect.getter(conv, "getStickTop") as? Boolean)?.let { json.put("stickTop", it) }
        }

        private fun fillPreview(conv: Any, json: JSONObject) {
            (Reflect.getter(conv, "getLastMessageCreateTime") as? Number)?.takeIf { it.toLong() > 0 }?.let {
                json.put("lastMessageTime", Time.fmt(it.toLong() / 1000))
            }
            Reflect.getter(conv, "getLastHintMessage")?.let { hint ->
                val text = hint?.toString()?.takeIf { it.isNotEmpty() && it != "null" }
                if (text != null) json.put("lastMessage", text)
            }
        }
    }

    fun sparkInfo(core: Any?, tool: Boolean = false, sample: Boolean = false): JSONObject? {
        if (core == null) return null
        val ext = Reflect.getter(core, "getExt") as? Map<*, *> ?: return null
        val hasPet = PET_KEYS.any { ext[it]?.toString()?.isNotBlank() == true }
        val raw = ext[SPARK_KEY]?.toString()
        if (raw.isNullOrBlank()) {
            if (tool && !hasPet) return null
            return JSONObject().put("hasSpark", false).put("petElf", hasPet).apply {
                if (!tool) put("absent", true)
            }
        }
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val out = JSONObject()
        out.put("petElf", hasPet)
        out.put("relationType", root.optJSONObject("consecutive_relation_info")?.optString("type") ?: "")
        if (!tool && !sample) out.put("raw", raw)

        val nowSec = System.currentTimeMillis() / 1000
        val expireTime = root.optLong("expire_time")
        val segments = root.optJSONArray("flame_infos")
        val guide = root.optJSONArray("biz_flame_infos")
        if (tool && (segments?.length() ?: 0) == 0 && (guide?.length() ?: 0) == 0) return out.put("hasSpark", false)
        if (!tool && segments == null && !root.has("biz_flame_infos")) return null
        val segment = segments?.let { pickSegment(it, nowSec) }
        if (!tool && segment != null && !segment.has("state")) return null
        if (sample) return JSONObject().put("state", segment?.optInt("state", -1) ?: -1)
        if (segment == null) {
            out.put("hasSpark", false)
            out.put("state", -1)
            out.put("days", 0)
            out.put("flameText", "")
            out.put("expireText", "")
            val text = guide?.optJSONObject(0)?.optString("text").orEmpty()
            if (tool || text.isNotEmpty()) out.put("stateText", text)
            if (!tool) out.put("expireTime", expireTime)
            out.put("needsRenewal", false)
            return out
        }

        val state = segment.optInt("state", -1)
        val primary = segment.optString("text")
        out.put("hasSpark", state >= 1)
        out.put("state", state)
        out.put("days", segment.optInt("real_days").takeIf { it > 0 } ?: segment.optInt("days"))
        out.put("stateText", primary.ifBlank { segment.optString("simplify_text") })
        out.put("level", segment.optString("level"))
        if (tool) {
            root.optJSONArray("effect_list")?.optJSONObject(0)?.let { out.put("effectKind", it.optString("kind")) }
        } else {
            out.put("start", segment.optLong("start"))
            out.put("end", segment.optLong("end"))
            out.put("expireTime", expireTime)
        }
        out.put("recoverDays", segment.optInt("recover_days"))
        out.put("recoverNeedDays", segment.optInt("recover_need_days", root.optInt("can_recover_days")))
        out.put("flameText", primary)
        out.put("expireText", if (primary.contains("消失")) primary else "")
        out.put("needsRenewal", state == 2 || state == 3)
        return out
    }

    private fun pickSegment(segments: JSONArray, nowSec: Long): JSONObject? {
        var i = 0
        while (i < segments.length()) {
            val seg = segments.optJSONObject(i)
            if (seg != null && seg.optLong("start") <= nowSec && nowSec < seg.optLong("end")) return seg
            i++
        }
        return null
    }
}

private object UserProfiles {
    private const val REPO = "com.ss.android.ugc.aweme.im.sdk.core.IMUserRepository"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.service.model.IMUser"
    private const val FUNCTION1 = "kotlin.jvm.functions.Function1"
    private const val CALLBACK_TIMEOUT_SEC = 3L
    private const val LOOKUP_TIMEOUT_MS = 6_000L
    private const val CACHE_CAP = 128

    private var chainMissLogged = false
    private var strategyLogged = false
    private val AVATAR_GETTERS =
        arrayOf("getDisplayAvatar", "getAvatarThumb", "getAvatar", "getAvatarPreview", "getLocalAvatar")

    class Profile(
        val nickname: String,
        val remark: String,
        val avatar: String,
    )

    private val pool =
        Executors.newFixedThreadPool(6) { runnable ->
            Thread(runnable, "spark-user").apply { isDaemon = true }
        }

    private val cache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, Profile>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Profile>): Boolean = size > CACHE_CAP
            },
        )

    private class Chain(
        val repositories: List<Any>,
        val fetchers: List<Method>,
        val requestType: Class<*>,
        val builderType: Class<*>?,
        val uidFields: List<Field>,
        val sceneField: Field?,
        val uidReader: Method?,
    )

    @Volatile
    private var chain: Chain? = null

    @Volatile
    private var off = false

    fun empty(): Map<String, Profile?> = emptyMap()

    fun lookup(uid: String, owner: String = AccountBridge.getCurrentUserId().orEmpty()): Profile? {
        if (uid.isBlank()) return null
        val key = "$owner/$uid"
        cache[key]?.let { return it }
        if (owner.isEmpty() || owner != AccountBridge.getCurrentUserId()) return null
        val link =
            chain() ?: run {
                if (!chainMissLogged) {
                    chainMissLogged = true
                    ModLog.w("对方资料链未建立：昵称/备注取不到，界面退化为 uid 尾号")
                }
                return null
            }
        ImUserRequestFactory.buildWithBuilder(link.requestType, link.builderType, uid)?.let { request ->
            queryWithRequest(link, uid, request)?.let { found ->
                logStrategy("Builder")
                if (owner == AccountBridge.getCurrentUserId()) cache[key] = found
                return found
            }
        }
        for (field in link.uidFields) {
            val request = ImUserRequestFactory.buildLegacy(link.requestType, field, link.sceneField, uid) ?: continue
            val found = queryWithRequest(link, uid, request)
            if (found != null) {
                logStrategy("旧版无参构造")
                if (owner == AccountBridge.getCurrentUserId()) cache[key] = found
                return found
            }
        }
        return null
    }

    fun preload(uids: Collection<String>, owner: String = AccountBridge.getCurrentUserId().orEmpty()): Map<String, Profile?> {
        if (uids.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Profile?>(uids.size)
        try {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LOOKUP_TIMEOUT_MS * 2L)
            val futures = uids.map { uid -> uid to pool.submit<Profile?> { lookup(uid, owner) } }
            for ((uid, future) in futures) {
                result[uid] = runCatching {
                    future.get((deadline - System.nanoTime()).coerceAtLeast(0L), TimeUnit.NANOSECONDS)
                }.getOrNull()
                if (!future.isDone) future.cancel(false)
            }
        } catch (t: Throwable) {
            ModLog.w("对方资料并发查询失败", t)
        }
        val missed = result.count { it.value == null }
        if (missed > 0) {
            ModLog.w("对方资料：${uids.size} 个中 $missed 个未取到（资料链=${if (chain == null) "未建立" else "已建立"}）")
        }
        return result
    }

    private fun logStrategy(strategy: String) {
        if (strategyLogged) return
        synchronized(this) {
            if (strategyLogged) return
            strategyLogged = true
        }
        ModLog.i("IM 资料查询路径=$strategy")
    }

    private fun extractProfile(
        link: Chain,
        uid: String,
        user: Any,
    ): Profile? {
        val gotUid = link.uidReader?.let { runCatching { it.invoke(user) as? String }.getOrNull() }
        if (!gotUid.isNullOrBlank() && gotUid != uid) return null
        val nickname = Reflect.getter(user, "getNickname") as? String ?: ""
        val remark = Reflect.getter(user, "getRemarkName") as? String ?: ""
        val avatar = pictureOf(user)
        if (nickname.isBlank() && remark.isBlank() && avatar.isBlank()) return null
        return Profile(nickname, remark, avatar)
    }

    private fun queryWithRequest(
        link: Chain,
        uid: String,
        request: Any,
    ): Profile? {
        for (fetcher in link.fetchers) {
            val isStatic = Modifier.isStatic(fetcher.modifiers)
            val targets: List<Any?> = if (isStatic) listOf(null) else link.repositories
            for (target in targets) {
                val user = callFetcher(fetcher, target, request) ?: continue
                extractProfile(link, uid, user)?.let { return it }
            }
        }
        return null
    }

    private fun callFetcher(
        fetcher: Method,
        repository: Any?,
        request: Any,
    ): Any? {
        if (!Modifier.isStatic(fetcher.modifiers) && repository == null) return null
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

    private fun pictureOf(user: Any): String {
        for (name in AVATAR_GETTERS) {
            val value = Reflect.getter(user, name) ?: continue
            if (value is String) {
                extractUrl(value).takeIf { it.isNotEmpty() }?.let { return it }
                continue
            }
            val urls =
                (Reflect.field(value, "urlList") as? List<*>)
                    ?: (Reflect.getter(value, "getUrlList") as? List<*>)
            urls?.firstOrNull()?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun extractUrl(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        if (raw.startsWith("http")) return raw
        return URL_RE.find(raw)?.value.orEmpty()
    }

    private fun chain(): Chain? {
        chain?.let { return it }
        if (off) return null
        synchronized(this) {
            chain?.let { return it }
            if (off) return null
            val built = runCatching { construct() }.getOrElse { error ->
                off = true
                ModLog.w(
                    "IM 资料链构建失败，本进程内不再重试：" +
                        (error.message ?: error.javaClass.simpleName),
                )
                return null
            }
            chain = built
            return built
        }
    }

    private fun construct(): Chain {
        val classLoader = HostRuntime.requireClassLoader()
        val repoClass = Class.forName(REPO, false, classLoader)
        val repositories =
            buildList {
                repoClass.declaredFields
                    .filter { Modifier.isStatic(it.modifiers) && it.type == repoClass }
                    .forEach { field ->
                        runCatching { field.apply { isAccessible = true }.get(null) }
                            .getOrNull()?.let { instance -> if (instance !in this) add(instance) }
                    }
                runCatching { repoClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }
                    .getOrNull()?.let { add(it) }
            }

        val userClass = Class.forName(IM_USER, false, classLoader)
        val fetchers =
            repoClass.declaredMethods
                .filter {
                    it.returnType.name == IM_USER && it.parameterCount == 2 && it.parameterTypes[1].name == FUNCTION1
                }.onEach { it.isAccessible = true }
                .sortedBy { if (it.name == "getUser") 0 else 1 }
        if (fetchers.isEmpty()) error("IMUserRepository 未找到 (请求, 回调) 形式的查询方法")
        val requestType = fetchers.first().parameterTypes[0]
        val hasStatic = fetchers.any { Modifier.isStatic(it.modifiers) }
        if (repositories.isEmpty() && !hasStatic) error("IMUserRepository 实例获取失败")
        val builderType = ImUserRequestFactory.builderType(requestType, classLoader)

        val uidFields = ImUserRequestFactory.uidFields(requestType)
        if (uidFields.isEmpty() && builderType == null) error("请求参数既无 Builder 也无 String 字段")
        val sceneField = ImUserRequestFactory.sceneField(requestType)
        ModLog.i(
            "IM 资料链已建立：实例=${repositories.size} 静态方法=$hasStatic Builder=${builderType != null}",
        )

        return Chain(
            repositories = repositories,
            fetchers = fetchers,
            requestType = requestType,
            builderType = builderType,
            uidFields = uidFields,
            sceneField = sceneField,
            uidReader = runCatching { userClass.getMethod("getUid") }.getOrNull(),
        )
    }
}
