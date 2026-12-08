package com.tiantong.spark.core

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object ContentFingerprint {
    private val WATCH_PREFIXES = listOf("assets/docs/manual.md", "assets/fonts/")

    fun sha256(apkBytes: ByteArray): String = try {
        val entries = extract(apkBytes)
        MessageDigest.getInstance("SHA-256").run {
            entries.forEach { (name, bytes) ->
                update(name.toByteArray(Charsets.UTF_8))
                update(bytes)
            }
            digest().toHex()
        }
    } catch (t: Throwable) {
        ""
    }

    private fun extract(apkBytes: ByteArray): List<Pair<String, ByteArray>> {
        val collected = ArrayList<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(apkBytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && WATCH_PREFIXES.any { entry.name.startsWith(it) }) {
                    collected += entry.name to zip.readBytes()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return collected.sortedBy { it.first }
    }

    private fun ByteArray.toHex(): String = joinToString(separator = "") { "%02x".format(it) }
}
