package com.tiantong.spark.app.config

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest

object EmojiImages {

    fun fileName(name: String): String = md5(name.trim()) + ".png"

    fun file(context: Context, name: String): File = File(File(context.cacheDir, "emojis"), fileName(name))

    fun bitmap(context: Context, name: String): Bitmap? {
        val f = file(context, name)
        if (f.isFile) {
            runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()?.let { return it }
        }
        return bundled(context, name)
    }

    fun bundled(context: Context, name: String): Bitmap? =
        runCatching {
            context.assets.open("emojis/" + fileName(name)).use { BitmapFactory.decodeStream(it) }
        }.getOrNull()

    fun names(context: Context): List<String> {
        val out = linkedSetOf<String>()
        runCatching {
            val f = File(File(context.cacheDir, "emojis"), "index.json")
            if (f.isFile) {
                val arr = org.json.JSONArray(f.readText())
                for (i in 0 until arr.length()) arr.optString(i)?.takeIf { it.isNotBlank() }?.let { out += it }
            }
        }
        com.tiantong.spark.app.config.BuiltinEmojiCatalog.names().forEach { out += it }
        return out.toList()
    }

    private fun md5(text: String): String =
        MessageDigest
            .getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
