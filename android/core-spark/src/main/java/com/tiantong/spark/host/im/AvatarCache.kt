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
    private const val CACHE_SUBDIR = "tc_effect/aweme/720x720/aweme-avatar"
    private const val FLUSH_THRESHOLD = 200 * 1024
    private const val MAX_BYTES = 512 * 1024
    private const val TIMEOUT_MS = 8_000
    private const val UA = "Mozilla/5.0 (Linux; Android 14)"

    fun sync(context: Context, items: Collection<Pair<String, String>>): Int {
        val cacheDir = runCatching {
            File(context.applicationInfo.dataDir, "files/$CACHE_SUBDIR")
        }.getOrNull()?.takeIf { it.isDirectory }

        val batch = UploadBatch(context)
        for ((uid, url) in items) {
            if (uid.isBlank() || url.isBlank()) continue
            val image = loadCached(cacheDir, url) ?: fetch(url) ?: continue
            batch.add(slotKey(uid), image, url)
            if (batch.pendingBytes >= FLUSH_THRESHOLD) batch.flush()
        }
        batch.flush()

        val pushed = batch.pushed
        if (pushed > 0) ModLog.i("头像同步 $pushed 张（按 uid 对应）")
        return pushed
    }

    private class UploadBatch(private val context: Context) {
        var pushed = 0
            private set
        var pendingBytes = 0
            private set

        private var keys = Bundle()
        private var sources = Bundle()

        fun add(slot: String, image: ByteArray, url: String) {
            keys.putByteArray(slot, image)
            sources.putString(slot, url)
            pendingBytes += image.size
        }

        fun flush() {
            if (keys.keySet().isEmpty()) return
            pushed += ConfigClient.putAvatars(context, keys, sources).coerceAtLeast(0)
            keys = Bundle()
            sources = Bundle()
            pendingBytes = 0
        }
    }

    private fun loadCached(dir: File?, url: String): ByteArray? {
        if (dir == null) return null
        val base = url.trim().substringAfterLast('/').substringBefore('?')
        if (base.isBlank()) return null
        val name = if (base.endsWith(".jpeg") || base.endsWith(".jpg")) base else "$base.jpeg"
        val file = File(dir, name)
        if (!file.isFile) return null
        return runCatching { file.readBytes() }
            .getOrNull()
            ?.takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
    }

    private fun fetch(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", UA)
            conn.instanceFollowRedirects = true
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            bytes.takeIf { it.isNotEmpty() && it.size <= MAX_BYTES }
        } catch (t: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun slotKey(uid: String): String =
        MessageDigest.getInstance("MD5").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
