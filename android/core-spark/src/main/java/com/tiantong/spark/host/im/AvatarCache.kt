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
        if (items.isEmpty()) return 0

        val source =
            runCatching { File(context.applicationInfo.dataDir, "files/$DOUYIN_AVATAR_DIR") }
                .getOrNull()
                ?.takeIf { it.isDirectory }

        var pushed = 0
        var batch = Bundle()
        var urls = Bundle()
        var batchBytes = 0
        for ((uid, url) in items) {
            if (uid.isBlank() || url.isBlank()) continue
            val bytes = readCached(source, url) ?: download(url) ?: continue
            val key = keyOf(uid)
            batch.putByteArray(key, bytes)
            urls.putString(key, url)
            batchBytes += bytes.size
            if (batchBytes >= BATCH_BYTES) {
                pushed += ConfigClient.putAvatars(context, batch, urls).coerceAtLeast(0)
                batch = Bundle()
                urls = Bundle()
                batchBytes = 0
            }
        }
        if (batch.keySet().isNotEmpty()) {
            pushed += ConfigClient.putAvatars(context, batch, urls).coerceAtLeast(0)
        }
        if (pushed > 0) ModLog.i("头像同步 $pushed 张（按 uid 对应）")
        return pushed
    }

    private fun readCached(
        dir: File?,
        url: String,
    ): ByteArray? {
        if (dir == null) return null
        val name = url.trim().substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() } ?: return null
        val file = File(dir, if (name.endsWith(".jpeg") || name.endsWith(".jpg")) name else "$name.jpeg")
        if (!file.isFile) return null
        return runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
    }

    private fun download(url: String): ByteArray? =
        runCatching {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.instanceFollowRedirects = true
                if (connection.responseCode !in 200..299) return null
                val bytes = connection.inputStream.use { it.readBytes() }
                bytes.takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

    private fun keyOf(uid: String): String =
        MessageDigest
            .getInstance("MD5")
            .digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
