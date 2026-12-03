package com.tiantong.spark.host.im

import android.content.Context
import android.os.Bundle
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.ModLog
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object EmojiImageCache {

    private const val MAX_IMAGE_BYTES = 512 * 1024

    private const val BATCH_BYTES = 200 * 1024

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14)"

    private const val DL_CACHE_DIR = "emoji_dl"

    fun sync(
        context: Context,
        items: Collection<Pair<String, String>>,
    ): Int {
        if (items.isEmpty()) return 0
        var pushed = 0
        var batch = Bundle()
        var batchBytes = 0
        var batchUrls = Bundle()
        var batchNames = Bundle()

        fun flush() {
            if (batch.isEmpty) return
            val written = ConfigClient.putEmojis(context, batch, batchUrls, batchNames)
            if (written > 0) pushed += written
            batch = Bundle()
            batchUrls = Bundle()
            batchNames = Bundle()
            batchBytes = 0
        }

        items.forEach { (name, url) ->
            if (name.isBlank() || url.isBlank()) return@forEach
            val bytes = download(context, url) ?: return@forEach
            if (bytes.size > MAX_IMAGE_BYTES) return@forEach
            batch.putByteArray(keyOf(name), bytes)
            batchUrls.putString(keyOf(name), url)
            batchNames.putString(keyOf(name), name.trim())
            batchBytes += bytes.size
            if (batchBytes >= BATCH_BYTES) flush()
        }
        flush()
        return pushed
    }

    private fun keyOf(name: String): String =
        MessageDigest
            .getInstance("MD5")
            .digest(name.trim().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun download(
        context: Context,
        url: String,
    ): ByteArray? {
        val cacheFile = File(File(context.cacheDir, DL_CACHE_DIR), objectKey(url))
        if (cacheFile.isFile && cacheFile.length() in 1..MAX_IMAGE_BYTES.toLong()) {
            runCatching { cacheFile.readBytes() }.getOrNull()?.let { return it }
        }
        val bytes = httpGet(url) ?: return null
        runCatching {
            cacheFile.parentFile?.mkdirs()
            cacheFile.writeBytes(bytes)
        }
        return bytes
    }

    private fun objectKey(url: String): String {
        val i = url.indexOf("/obj/")
        val tail = if (i >= 0) url.substring(i) else url
        return MessageDigest
            .getInstance("MD5")
            .digest(tail.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun httpGet(url: String): ByteArray? {
        var connection: HttpURLConnection? = null
        return runCatching {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (connection!!.responseCode !in 200..299) return null
            val length = connection!!.contentLengthLong
            if (length in 1..MAX_IMAGE_BYTES.toLong()) {
                val buffer = ByteArray(length.toInt())
                connection!!.inputStream.use { it.readFully(buffer) }
                buffer
            } else {
                connection!!.inputStream.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8 * 1024)
                    while (true) {
                        val read = stream.read(chunk)
                        if (read <= 0) break
                        out.write(chunk, 0, read)
                        if (out.size() > MAX_IMAGE_BYTES) return null
                    }
                    out.toByteArray()
                }
            }
        }.onFailure { ModLog.w("表情图下载失败：$url", it) }.getOrNull()
            ?: run {
                connection?.disconnect()
                null
            }
    }

    private fun java.io.InputStream.readFully(target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = read(target, offset, target.size - offset)
            if (read <= 0) break
            offset += read
        }
    }
}
