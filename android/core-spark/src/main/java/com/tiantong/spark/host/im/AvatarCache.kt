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
    private const val SYNC_BUDGET_MS = 30_000L

    private val failedUrls: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    @Volatile
    private var lastFetchError: String? = null

    fun sync(context: Context, items: Collection<Pair<String, String>>): Int {
        val cacheDir = runCatching {
            File(context.applicationInfo.dataDir, "files/$CACHE_SUBDIR")
        }.getOrNull()?.takeIf { it.isDirectory }

        val batch = UploadBatch(context)
        val deadline = System.currentTimeMillis() + SYNC_BUDGET_MS
        var fromCache = 0
        var fromNet = 0
        var failed = 0
        val reasons = LinkedHashMap<String, Int>()

        fun fail(reason: String) {
            failed++
            reasons[reason] = (reasons[reason] ?: 0) + 1
        }

        for ((uid, url) in items) {
            if (uid.isBlank() || url.isBlank()) continue
            val cached = loadCached(cacheDir, url)
            val image =
                if (cached != null) {
                    fromCache++
                    cached
                } else {
                    when {
                        url in failedUrls -> {
                            fail("本轮已失败")
                            continue
                        }
                        System.currentTimeMillis() >= deadline -> {
                            fail("超出同步预算")
                            continue
                        }
                    }
                    val fetched = fetch(url)
                    if (fetched == null) {
                        failedUrls.add(url)
                        fail(lastFetchError ?: "未知")
                        continue
                    }
                    fromNet++
                    fetched
                }
            batch.add(slotKey(uid), image, url)
            if (batch.pendingBytes >= FLUSH_THRESHOLD) batch.flush()
        }
        batch.flush()

        val pushed = batch.pushed
        if (fromCache + fromNet + failed > 0) {
            val detail = reasons.entries.joinToString("，") { "${it.key}×${it.value}" }
            ModLog.i(
                "头像同步：缓存 $fromCache / 下载 $fromNet / 失败 $failed / 落地 $pushed" +
                    if (detail.isEmpty()) "" else "；失败原因 $detail",
            )
        }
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
        lastFetchError = null
        var conn: HttpURLConnection? = null
        return try {
            val target = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
            conn = URL(target).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", UA)
            conn.instanceFollowRedirects = true
            val code = conn.responseCode
            if (code !in 200..299) {
                lastFetchError = "HTTP $code"
                return null
            }
            val type = conn.contentType.orEmpty()
            if (!type.startsWith("image/")) {
                lastFetchError = "非图片 $type"
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            when {
                bytes.isEmpty() -> {
                    lastFetchError = "空响应"
                    null
                }
                bytes.size > MAX_BYTES -> {
                    lastFetchError = "超限 ${bytes.size} 字节"
                    null
                }
                else -> bytes
            }
        } catch (t: Throwable) {
            lastFetchError = t.javaClass.simpleName + (t.message?.let { ": $it" } ?: "")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun slotKey(uid: String): String =
        MessageDigest.getInstance("MD5").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
