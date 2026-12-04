package com.tiantong.spark.host.im

import android.content.Context
import android.os.Bundle
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.ModLog
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object AvatarCache {

    private const val DOUYIN_AVATAR_DIR = "tc_effect/aweme/720x720/aweme-avatar"

    private const val BATCH_BYTES = 200 * 1024

    private const val MAX_IMAGE_BYTES = 512 * 1024

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14)"

    fun sync(
        context: Context,
        items: Collection<Pair<String, String>>,
    ): Int {
        val source = runCatching { File(context.applicationInfo.dataDir, "files/$DOUYIN_AVATAR_DIR") }
            .getOrNull()
            ?.takeIf { it.isDirectory }

        var pushed = 0
        var keys = Bundle()
        var sources = Bundle()
        var pending = 0

        fun flush() {
            if (keys.keySet().isEmpty()) return
            pushed += ConfigClient.putAvatars(context, keys, sources).coerceAtLeast(0)
            keys = Bundle()
            sources = Bundle()
            pending = 0
        }

        for ((uid, url) in items) {
            if (uid.isBlank() || url.isBlank()) continue
            val image = readCached(source, url) ?: download(url) ?: continue
            val slot = keyOf(uid)
            keys.putByteArray(slot, image)
            sources.putString(slot, url)
            pending += image.size
            if (pending >= BATCH_BYTES) flush()
        }
        flush()

        if (pushed > 0) ModLog.i("头像同步 $pushed 张（按 uid 对应）")
        return pushed
    }

    private fun readCached(dir: File?, url: String): ByteArray? {
        if (dir == null) return null
        val base = url.trim().substringAfterLast('/').substringBefore('?')
        if (base.isBlank()) return null
        val name = if (base.endsWith(".jpeg") || base.endsWith(".jpg")) base else "$base.jpeg"
        val file = File(dir, name)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
    }

    private fun download(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            bytes.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
        } catch (t: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun keyOf(uid: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(uid.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
