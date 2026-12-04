package com.tiantong.spark.core

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object ContentFingerprint {
    private val WATCHED = arrayOf("assets/docs/manual.md", "assets/fonts/")

    fun sha256(apkBytes: ByteArray): String {
        val entries = try {
            collect(apkBytes)
        } catch (t: Throwable) {
            return ""
        }
        return digest(entries)
    }

    private fun collect(apkBytes: ByteArray): List<Pair<String, ByteArray>> {
        val found = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(apkBytes)).use { stream ->
            while (true) {
                val next = stream.nextEntry ?: break
                if (!next.isDirectory && WATCHED.any(next.name::startsWith)) {
                    found[next.name] = stream.readBytes()
                }
                stream.closeEntry()
            }
        }
        return found.entries.sortedBy { it.key }.map { it.key to it.value }
    }

    private fun digest(entries: List<Pair<String, ByteArray>>): String {
        val md = MessageDigest.getInstance("SHA-256")
        entries.forEach { (path, content) ->
            md.update(path.toByteArray(Charsets.UTF_8))
            md.update(content)
        }
        return md.digest().joinToString(separator = "") { byte -> "%02x".format(byte) }
    }
}
