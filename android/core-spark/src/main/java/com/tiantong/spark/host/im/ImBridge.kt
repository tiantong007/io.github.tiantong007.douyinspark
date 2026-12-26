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
        val selfUid = AccountBridge.getCurrentUserId()
        if (selfUid.isNullOrBlank()) return Json.err("未登录")

        val feed = sdkFeed() ?: return Json.err("会话列表模型获取失败（IM 未初始化或链路变动）")
        val list =
            Reflect.getter(feed, "getAllConversationSync") as? List<*>
                ?: return Json.err("会话列表读取失败")

        val profiles =
            if (resolveUsers) UserProfiles.warm(list, selfUid, limit, isGroup) else UserProfiles.empty()

        val mapper = ConversationMapper(selfUid, withSpark, profiles, resolveUsers)
        val rows = JSONArray()
        for (conv in list) {
            if (conv == null) continue
            if (rows.length() >= limit) break
            val group = detectGroup(conv) ?: continue
            if (isGroup != null && group != isGroup) continue
            val row = runCatching { mapper.map(conv) }.getOrNull() ?: continue
            if (matches(row, keyword, isGroup)) rows.put(row)
        }

        return JSONObject()
            .put("ok", true)
            .put("total", list.size)
            .put("conversations", rows)
            .toString()
    }

    private fun sdkFeed(): Any? =
        runCatching {
            val sdk = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
            val instance = sdk.getDeclaredField("INSTANCE").get(null)!!
            val client = Reflect.getter(instance, "getImSdkClient") ?: return null
            val service = Reflect.getter(client, "getIIMSdkModelService") ?: return null
            Reflect.getter(service, "getConversationListModel")
        }.getOrNull()

    private fun detectGroup(conv: Any): Boolean? =
        runCatching {
            val kind = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
            (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (kind == 2)
        }.getOrNull()

    private fun matches(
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

    private fun asLong(
        target: Any,
        getter: String,
    ): Long =
        when (val value = Reflect.getter(target, getter)) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: 0L
            else -> 0L
        }

    private fun mapToJson(raw: Any?): JSONObject? {
        val map = raw as? Map<*, *> ?: return null
        val json = JSONObject()
        for ((k, v) in map) {
            if (k == null) continue
            json.put(k.toString(), v?.toString() ?: "")
        }
        return json.takeIf { it.length() > 0 }
    }

    private class ConversationMapper(
        private val selfUid: String?,
        private val withSpark: Boolean,
        private val profiles: Map<String, UserProfiles.Profile?>,
        private val lookupUser: Boolean,
    ) {
        fun map(conv: Any): JSONObject {
            val json = JSONObject()
            json.put("conversationId", Reflect.getter(conv, "getConversationId")?.toString() ?: "")
            json.put("conversationShortId", asLong(conv, "getConversationShortId"))
            val kind = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
            json.put("conversationType", kind)
            val group = (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (kind == 2)
            json.put("isGroup", group)

            if (!group) {
                val ids = memberIds(conv)
                val peer = peerAmong(ids, selfUid)
                json.put("peerUid", peer)
                if (peer.isEmpty() && ids.isNotEmpty() && ids.all { it == selfUid }) {
                    json.put("name", "我自己")
                }
            }

            fillName(conv, json)
            if (!group && lookupUser) fillProfile(json)
            fillCounters(conv, json)
            fillPreview(conv, json)
            mapToJson(Reflect.getter(conv, "getExt"))?.let { json.put("ext", it) }
            mapToJson(Reflect.getter(conv, "getLocalExt"))?.let { json.put("localExt", it) }
            if (withSpark) buildSpark(conv)?.let { json.put("spark", it) }
            return json
        }

        private fun fillName(conv: Any, json: JSONObject) {
            val core = Reflect.getter(conv, "getCoreInfo") ?: return
            val coreName = (Reflect.getter(core, "getName") as? String)?.takeIf { it.isNotEmpty() }
            if (coreName != null) {
                json.put("name", coreName)
            } else if (json.optBoolean("isGroup")) {
                val ext = Reflect.getter(core, "getExt") as? Map<*, *>
                val fallbackName =
                    ext?.let { map ->
                        listOf("a:s_group_name", "group_name", "name")
                            .firstNotNullOfOrNull { key -> map[key]?.toString()?.takeIf { it.isNotBlank() } }
                    }
                if (fallbackName != null) json.put("name", fallbackName)
            }
            if (!json.has("peerAvatar")) {
                (Reflect.getter(core, "getIcon") as? String)?.let { json.put("peerAvatar", it) }
            }
        }

        private fun fillProfile(json: JSONObject) {
            val peer = json.optString("peerUid").takeIf { it.isNotBlank() } ?: return
            val profile = (if (profiles.containsKey(peer)) profiles[peer] else UserProfiles.lookup(peer)) ?: return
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

        private fun buildSpark(conv: Any): JSONObject? {
            val core = Reflect.getter(conv, "getCoreInfo") ?: return null
            val ext = Reflect.getter(core, "getExt") as? Map<*, *> ?: return null
            val hasPet = PET_KEYS.any { ext[it]?.toString()?.isNotBlank() == true }
            val raw = ext[SPARK_KEY]?.toString()
            if (raw.isNullOrBlank()) {
                return if (!hasPet) null else JSONObject().put("hasSpark", false).put("petElf", true)
            }
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
            val out = JSONObject()
            out.put("petElf", hasPet)
            out.put("relationType", root.optJSONObject("consecutive_relation_info")?.optString("type") ?: "")
            out.put("raw", raw)

            val nowSec = System.currentTimeMillis() / 1000
            val expireTime = root.optLong("expire_time")
            val segment = root.optJSONArray("flame_infos")?.let { pickSegment(it, nowSec) }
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
            val primary = segment.optString("text")
            out.put("hasSpark", state >= 1)
            out.put("state", state)
            out.put("days", segment.optInt("real_days").takeIf { it > 0 } ?: segment.optInt("days"))
            out.put("stateText", primary.ifBlank { segment.optString("simplify_text") })
            out.put("level", segment.optString("level"))
            out.put("start", segment.optLong("start"))
            out.put("end", segment.optLong("end"))
            out.put("recoverDays", segment.optInt("recover_days"))
            out.put("recoverNeedDays", segment.optInt("recover_need_days", root.optInt("can_recover_days")))
            out.put("flameText", primary)
            out.put("expireText", if (primary.contains("消失")) primary else "")
            out.put("expireTime", expireTime)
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
}

private object UserProfiles {
    private const val REPO = "com.ss.android.ugc.aweme.im.sdk.core.IMUserRepository"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.service.model.IMUser"
    private const val FUNCTION1 = "kotlin.jvm.functions.Function1"
    private const val UID_FIELD = "LIZ"
    private const val SCENE = "CACHE_DB_NET"
    private const val CALLBACK_TIMEOUT_SEC = 3L
    private const val LOOKUP_TIMEOUT_MS = 6_000L
    private const val CACHE_CAP = 128

    private var chainMissLogged = false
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
        val directFetchers: List<Method>,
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

    fun warm(
        conversations: List<*>,
        selfUid: String?,
        limit: Int,
        isGroup: Boolean?,
    ): Map<String, Profile?> {
        if (isGroup == true) return emptyMap()
        val peers = LinkedHashSet<String>()
        var counted = 0
        for (conv in conversations) {
            if (conv == null) continue
            if (counted >= limit) break
            val group =
                runCatching {
                    val kind = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt() ?: 0
                    (Reflect.getter(conv, "isGroupChat") as? Boolean) ?: (kind == 2)
                }.getOrNull() ?: continue
            if (group) continue
            if (isGroup != null && group != isGroup) continue
            val ids =
                (Reflect.getter(conv, "getMemberIds") as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
            val peer = ids.firstOrNull { it != selfUid && it.isNotBlank() && it != "0" }
            if (!peer.isNullOrEmpty()) peers.add(peer)
            counted++
        }
        return if (peers.isEmpty()) emptyMap() else preload(peers)
    }

    fun lookup(uid: String): Profile? {
        if (uid.isBlank()) return null
        cache[uid]?.let { return it }
        val link =
            chain() ?: run {
                if (!chainMissLogged) {
                    chainMissLogged = true
                    ModLog.w("对方资料链未建立：昵称/备注取不到，界面退化为 uid 尾号")
                }
                return null
            }
        queryDirect(link, uid)?.let { found ->
            cache[uid] = found
            return found
        }
        buildRequestViaBuilder(link, uid)?.let { builtReq ->
            queryWithRequest(link, uid, builtReq)?.let { found ->
                cache[uid] = found
                return found
            }
        }
        for (field in link.uidFields) {
            val found = queryOnce(link, uid, field)
            if (found != null) {
                cache[uid] = found
                return found
            }
        }
        return null
    }

    fun preload(uids: Collection<String>): Map<String, Profile?> {
        if (uids.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Profile?>(uids.size)
        try {
            val futures = uids.map { uid -> uid to pool.submit<Profile?> { lookup(uid) } }
            for ((uid, future) in futures) {
                result[uid] = runCatching { future.get(LOOKUP_TIMEOUT_MS, TimeUnit.MILLISECONDS) }.getOrNull()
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

    private fun extractProfile(link: Chain, uid: String, user: Any): Profile? {
        val gotUid = link.uidReader?.let { runCatching { it.invoke(user) as? String }.getOrNull() }
        if (!gotUid.isNullOrBlank() && gotUid != uid) return null
        val nickname = Reflect.getter(user, "getNickname") as? String ?: ""
        val remark = Reflect.getter(user, "getRemarkName") as? String ?: ""
        val avatar = pictureOf(user)
        if (nickname.isBlank() && remark.isBlank() && avatar.isBlank()) return null
        return Profile(nickname, remark, avatar)
    }

    private fun queryDirect(link: Chain, uid: String): Profile? {
        for (method in link.directFetchers) {
            val isStatic = java.lang.reflect.Modifier.isStatic(method.modifiers)
            val targets: List<Any?> = if (isStatic) listOf(null) else link.repositories
            for (target in targets) {
                val user = runCatching { method.invoke(target, uid, "", "spark", false) }.getOrNull() ?: continue
                extractProfile(link, uid, user)?.let { return it }
            }
        }
        return null
    }

    private fun buildRequestViaBuilder(link: Chain, uid: String): Any? {
        val bType = link.builderType ?: return null
        return runCatching {
            val builder = bType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            runCatching { bType.getMethod("setUid", String::class.java).invoke(builder, uid) }
            runCatching { bType.getMethod("setSource", String::class.java).invoke(builder, "spark") }
            val sceneMethod = bType.methods.firstOrNull { it.name == "setScene" && it.parameterCount == 1 }
            if (sceneMethod != null) {
                val enumType = sceneMethod.parameterTypes[0]
                val sceneVal = enumType.enumConstants?.firstOrNull { (it as Enum<*>).name == SCENE }
                if (sceneVal != null) runCatching { sceneMethod.invoke(builder, sceneVal) }
            }
            bType.getMethod("build").invoke(builder)
        }.getOrNull()
    }

    private fun queryWithRequest(link: Chain, uid: String, request: Any): Profile? {
        for (fetcher in link.fetchers) {
            val isStatic = java.lang.reflect.Modifier.isStatic(fetcher.modifiers)
            val targets: List<Any?> = if (isStatic) listOf(null) else link.repositories
            for (target in targets) {
                val user = callFetcher(fetcher, target, request) ?: continue
                extractProfile(link, uid, user)?.let { return it }
            }
        }
        return null
    }

    private fun queryOnce(
        link: Chain,
        uid: String,
        uidField: Field,
    ): Profile? {
        val request =
            runCatching {
                link.requestType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            }.getOrNull() ?: return null
        runCatching { uidField.set(request, uid) }
        link.sceneField?.let { scene ->
            scene.type.enumConstants?.firstOrNull { (it as Enum<*>).name == SCENE }?.let {
                runCatching { scene.set(request, it) }
            }
        }
        return queryWithRequest(link, uid, request)
    }

    private fun callFetcher(
        fetcher: Method,
        repository: Any?,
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
                runCatching { repoClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null) }
                    .getOrNull()?.let { add(it) }
                repoClass.declaredFields
                    .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == repoClass }
                    .forEach { field ->
                        runCatching { field.apply { isAccessible = true }.get(null) }
                            .getOrNull()?.let { inst -> if (inst !in this) add(inst) }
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

        val directFetchers =
            repoClass.declaredMethods
                .filter {
                    it.returnType.name == IM_USER &&
                        it.parameterCount == 4 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.parameterTypes[1] == String::class.java &&
                        it.parameterTypes[2] == String::class.java &&
                        it.parameterTypes[3] == Boolean::class.javaPrimitiveType
                }.onEach { it.isAccessible = true }

        val hasStatic =
            fetchers.any { java.lang.reflect.Modifier.isStatic(it.modifiers) } ||
                directFetchers.any { java.lang.reflect.Modifier.isStatic(it.modifiers) }
        if (repositories.isEmpty() && !hasStatic) error("IMUserRepository 实例获取失败")
        if (fetchers.isEmpty() && directFetchers.isEmpty()) error("IMUserRepository 未找到可用查询方法")

        val requestType = fetchers.firstOrNull()?.parameterTypes?.firstOrNull() ?: Any::class.java
        val builderType = runCatching { Class.forName("${requestType.name}\$Builder", false, classLoader) }.getOrNull()

        val fields = if (requestType != Any::class.java) Reflect.fieldsOf(requestType).values.toList() else emptyList()
        val uidFields = fields.filter { it.type == String::class.java }.sortedBy { if (it.name == UID_FIELD) 0 else 1 }
        val sceneField =
            fields.firstOrNull { field ->
                field.type.isEnum && field.type.enumConstants?.any { (it as Enum<*>).name == SCENE } == true
            }

        return Chain(
            repositories = repositories,
            fetchers = fetchers,
            directFetchers = directFetchers,
            requestType = requestType,
            builderType = builderType,
            uidFields = uidFields,
            sceneField = sceneField,
            uidReader = runCatching { userClass.getMethod("getUid") }.getOrNull(),
        )
    }
}
