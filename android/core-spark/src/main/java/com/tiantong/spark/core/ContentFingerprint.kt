package com.tiantong.spark.core

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

object ContentFingerprint {

    private val PREFIXES =
        listOf(
            "assets/docs/manual.md",
            "assets/fonts/",
        )

    fun sha256(apkBytes: ByteArray): String =
        runCatching {

            val found = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(apkBytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && PREFIXES.any { entry.name.startsWith(it) }) {
                        found[entry.name] = zip.readBytes()
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            val md = MessageDigest.getInstance("SHA-256")
            found.toSortedMap().forEach { (name, bytes) ->
                md.update(name.toByteArray(Charsets.UTF_8))
                md.update(bytes)
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
}
