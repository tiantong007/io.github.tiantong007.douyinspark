package com.tiantong.spark.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

object ApkFingerprint {
    private const val BLOCK_ID_V2 = 0x7109871AL
    private const val BLOCK_ID_V3 = 0xF05368C0L
    private const val BLOCK_ID_V31 = 0x1B93AD61L

    private val SIGNING_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)

    fun sha256Certificates(data: ByteArray): List<ByteArray> =
        try {
            val cd = centralDirectoryOffset(data)
            if (cd == null) {
                emptyList()
            } else {
                collectCertificates(data, cd).distinctBy { der ->
                    der.joinToString(separator = "") { b -> "%02x".format(b) }
                }
            }
        } catch (t: Throwable) {
            emptyList()
        }

    private fun centralDirectoryOffset(data: ByteArray): Long? {
        val eocd = findEocd(data) ?: return null
        return readU32(data, eocd + 16)
    }

    private fun collectCertificates(data: ByteArray, cd: Long): List<ByteArray> {
        if (cd < 24 || cd > data.size) return emptyList()
        val cdInt = cd.toInt()
        val blockSize = readU64(data, cdInt - 24)
        if (blockSize <= 0 || blockSize + 8 > cd) return emptyList()
        if (!data.copyOfRange(cdInt - 16, cdInt).contentEquals(SIGNING_BLOCK_MAGIC)) return emptyList()

        val pairsEnd = cdInt - 24
        var cursor = cdInt - blockSize.toInt()
        val result = mutableListOf<ByteArray>()
        while (cursor + 8 <= pairsEnd) {
            val pairLength = readU64(data, cursor).toInt()
            if (pairLength < 4 || cursor + 8 + pairLength > pairsEnd) break
            val blockId = readU32(data, cursor + 8)
            if (blockId == BLOCK_ID_V2 || blockId == BLOCK_ID_V3 || blockId == BLOCK_ID_V31) {
                result += certificatesOf(data.copyOfRange(cursor + 12, cursor + 8 + pairLength))
            }
            cursor += 8 + pairLength
        }
        return result
    }

    private fun certificatesOf(pair: ByteArray): List<ByteArray> {
        val signers = lengthPrefixed(pair, 0)?.first ?: return emptyList()
        var cursor = 0
        while (cursor < signers.size) {
            val (signer, nextSigner) = lengthPrefixed(signers, cursor) ?: return emptyList()
            cursor = nextSigner
            val signedData = lengthPrefixed(signer, 0)?.first ?: return emptyList()
            val afterDigests = lengthPrefixed(signedData, 0)?.second ?: return emptyList()
            val certBlob = lengthPrefixed(signedData, afterDigests)?.first ?: return emptyList()

            val certs = mutableListOf<ByteArray>()
            var q = 0
            while (q < certBlob.size) {
                val (der, after) = lengthPrefixed(certBlob, q) ?: return emptyList()
                q = after
                certs += MessageDigest.getInstance("SHA-256").digest(der)
            }
            if (certs.isNotEmpty()) return certs
        }
        return emptyList()
    }

    private fun lengthPrefixed(data: ByteArray, offset: Int): Pair<ByteArray, Int>? {
        if (offset < 0 || offset + 4 > data.size) return null
        val length = readU32(data, offset).toInt()
        if (length < 0 || offset + 4 + length > data.size) return null
        val end = offset + 4 + length
        return data.copyOfRange(offset + 4, end) to end
    }

    private fun findEocd(data: ByteArray): Int? {
        val stop = maxOf(0, data.size - 65_557)
        return (data.size - 22 downTo stop).firstOrNull { i ->
            data[i] == 0x50.toByte() &&
                data[i + 1] == 0x4B.toByte() &&
                data[i + 2] == 0x05.toByte() &&
                data[i + 3] == 0x06.toByte()
        }
    }

    private fun readU32(data: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL

    private fun readU64(data: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(data, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long
}
