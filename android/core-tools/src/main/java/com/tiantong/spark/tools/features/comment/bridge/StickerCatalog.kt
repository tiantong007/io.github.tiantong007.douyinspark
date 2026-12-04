package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.core.Reflect
import java.util.concurrent.ConcurrentHashMap

object StickerCatalog {
    private val byId = ConcurrentHashMap<String, Any>()

    fun remember(emojis: List<Any?>) {
        for (emoji in emojis) {
            emoji ?: continue
            val id = Reflect.field(emoji, "id")?.toString()?.takeIf { it.isNotEmpty() } ?: continue
            byId[id] = emoji
        }
    }

    fun find(id: String): Any? = byId[id]
}
