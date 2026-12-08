package com.tiantong.spark.host.im

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.tiantong.spark.core.ModLog

object HostEmojiCatalog {

    data class Item(
        val name: String,
        val staticUrl: String,
        val animateUrl: String,
        val bizType: Int,
    )

    @Volatile
    private var cache: List<Item>? = null

    fun items(context: Context): List<Item> {
        cache?.let { return it }
        val loaded = runCatching { parse(context) }.getOrDefault(emptyList())
        cache = loaded

        com.tiantong.spark.core.ModLog.i(
            if (loaded.isEmpty()) "表情目录：没读到（退回内置）" else "表情目录：${loaded.size} 个",
        )
        return loaded
    }

    fun invalidate() {
        cache = null
    }

    private fun parse(context: Context): List<Item> {
        val repos = java.io.File(context.filesDir, "keva/repo")
        val files =
            repos.listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("imbase_") }
                ?.map { java.io.File(it, "strategy_config.sgv") }
                ?.filter { it.isFile }
                ?: return emptyList()
        for (file in files) {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            val key = "\"interactive_resource_config\"".toByteArray()
            val start = indexOf(bytes, key)
            if (start < 0) continue
            var brace = -1
            for (i in start until bytes.size) {
                if (bytes[i] == '{'.code.toByte()) {
                    brace = i
                    break
                }
            }
            if (brace < 0) continue

            var depth = 0
            var end = -1
            for (i in brace until bytes.size) {
                when (bytes[i]) {
                    '{'.code.toByte() -> depth++
                    '}'.code.toByte() -> {
                        depth--
                        if (depth == 0) {
                            end = i + 1
                            break
                        }
                    }
                }
            }
            if (end <= brace) continue
            val root =
                runCatching { JSONObject(String(bytes, brace, end - brace, Charsets.UTF_8)) }
                    .getOrNull() ?: continue
            val out = mutableListOf<Item>()
            root.keys().forEach { group ->
                val node = root.optJSONObject(group) ?: return@forEach
                val list = node.optJSONArray("interactive_resources") ?: return@forEach
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val name = item.optString("display_name")
                    val static = item.optString("static_url")
                    if (name.isBlank() || static.isBlank()) continue
                    out += Item(name, static, item.optString("animate_url"), item.optInt("biz_type", 1))
                }
            }
            if (out.isNotEmpty()) return out
        }
        return emptyList()
    }

    fun json(context: Context): String {
        val array = JSONArray()
        items(context).forEach { item ->
            array.put(
                JSONObject()
                    .put("name", item.name)
                    .put("static", item.staticUrl)
                    .put("animate", item.animateUrl),
            )
        }
        return array.toString()
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
