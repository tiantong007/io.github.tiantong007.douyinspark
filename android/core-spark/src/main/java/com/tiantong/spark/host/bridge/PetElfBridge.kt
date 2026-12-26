package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import org.json.JSONObject

data class PetCloseness(
    val level: Int,
    val closeness: Int,
    val target: Int,
)

object PetElfBridge {

    private val PET_CACHE_CLASS = "X.1L2N".also { "obfuscated-ok: 宿主 PetElfInfoCache 混淆名，按宿主版本 410701 定位" }
    private const val PET_CACHE_METHOD = "LIZ"
    private const val PET_MODULE_CLASS = "com.ss.android.ugc.aweme.im.streak.model.PetInfoModule"
    private const val CONVERSATION_CLASS = "com.bytedance.im.core.model.Conversation"
    private const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"

    fun closeness(context: Context, wanted: Set<String>): Map<String, PetCloseness> {
        if (wanted.isEmpty()) return emptyMap()
        return runCatching { read(wanted) }.getOrElse {
            ModLog.w("精灵亲密度读取失败", it)
            emptyMap()
        }
    }

    fun friendConversationShortIds(
        context: Context,
        preferredFullIds: Set<String> = emptySet(),
    ): List<String> = friendConversationIds(context, preferredFullIds).map { it.second }

    fun friendConversationIds(
        context: Context,
        preferredFullIds: Set<String> = emptySet(),
    ): List<Pair<String, String>> {
        return runCatching {
            val friends =
                conversations().mapNotNull { conv ->
                    conv ?: return@mapNotNull null
                    val type = (Reflect.getter(conv, "getConversationType") as? Number)?.toInt()
                    if (type != 1) return@mapNotNull null
                    val shortId =
                        (Reflect.getter(conv, "getConversationShortId") as? Number)
                            ?.toLong()
                            ?.takeIf { it > 0 }
                            ?.toString()
                            ?: return@mapNotNull null
                    val fullId = Reflect.getter(conv, "getConversationId")?.toString().orEmpty()
                    fullId to shortId
                }
            val preferred = friends.filter { it.first in preferredFullIds }
            (preferred + friends).distinctBy { it.second }
        }.onFailure {
            ModLog.w("读取精灵会话短 ID 失败", it)
        }.getOrDefault(emptyList())
    }

    private fun read(wanted: Set<String>): Map<String, PetCloseness> {
        val loader = HostRuntime.requireClassLoader()
        val cacheClass = Class.forName(PET_CACHE_CLASS, false, loader)
        val moduleClass = Class.forName(PET_MODULE_CLASS, false, loader)
        val module =
            moduleClass.enumConstants?.firstOrNull { (it as Enum<*>).name == "Closeness" }
                ?: return emptyMap()
        val method =
            cacheClass.getDeclaredMethod(
                PET_CACHE_METHOD,
                Class.forName(CONVERSATION_CLASS, false, loader),
                moduleClass,
            )
        method.isAccessible = true
        val result = mutableMapOf<String, PetCloseness>()
        conversations().forEach { conv ->
            if (conv == null) return@forEach
            val id = Reflect.getter(conv, "getConversationId")?.toString() ?: return@forEach
            if (id !in wanted) return@forEach
            val raw = runCatching { method.invoke(null, conv, module) }.getOrNull()
            val closeness = parseCloseness(raw) ?: runCatching {
                val shortId = (Reflect.getter(conv, "getConversationShortId") as? Number)?.toLong()
                    ?: return@runCatching null
                val array = java.lang.reflect.Array.newInstance(moduleClass, 1)
                java.lang.reflect.Array.set(array, 0, module)
                val batch =
                    cacheClass.getDeclaredMethod(
                        "LIZIZ",
                        Long::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        array.javaClass,
                    )
                batch.isAccessible = true
                val map = batch.invoke(null, shortId, true, array) as? Map<*, *> ?: return@runCatching null
                val hit = map.entries.firstOrNull { it.key?.toString() == "Closeness" }?.value
                parseCloseness(hit)
            }.getOrNull() ?: return@forEach
            val level = closeness.optInt("level_num")
            if (level > 0) {
                result[id] =
                    PetCloseness(
                        level = level,
                        closeness = closeness.optInt("total"),
                        target = closeness.optInt("level_target"),
                    )
            }
        }
        return result
    }

    private fun parseCloseness(raw: Any?): JSONObject? =
        runCatching { JSONObject(raw.toString()) }
            .getOrNull()
            ?.optJSONObject("data")
            ?.optJSONObject("closeness")

    private fun conversations(): List<*> =
        runCatching {
            val sdk = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
            val instance = sdk.getDeclaredField("INSTANCE").get(null) ?: return emptyList<Any>()
            val client = Reflect.getter(instance, "getImSdkClient") ?: return emptyList<Any>()
            val service = Reflect.getter(client, "getIIMSdkModelService") ?: return emptyList<Any>()
            val feed = Reflect.getter(service, "getConversationListModel") ?: return emptyList<Any>()
            Reflect.getter(feed, "getAllConversationSync") as? List<*> ?: emptyList<Any>()
        }.getOrDefault(emptyList())
}
