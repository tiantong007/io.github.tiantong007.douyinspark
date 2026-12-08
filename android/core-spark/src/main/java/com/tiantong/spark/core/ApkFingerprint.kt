package com.tiantong.spark.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

object ApkFingerprint {
    private const val ID_V2 = 0x7109871AL
    private const val ID_V3 = 0xF05368C0L
    private const val ID_V31 = 0x1B93AD61L
    private val SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)

    fun sha256Certificates(data: ByteArray): List<ByteArray> = try {
        val cd = centralDirOffset(data) ?: return emptyList()
        collectSigningCerts(data, cd).distinctBy { it.toHex() }
    } catch (t: Throwable) {
        emptyList()
    }

    private fun centralDirOffset(data: ByteArray): Long? {
        val eocd = locateEocd(data) ?: return null
        return u32(data, eocd + 16)
    }

    private fun collectSigningCerts(data: ByteArray, cd: Long): List<ByteArray> {
        if (cd < 24L || cd > data.size) return emptyList()
        val cdI = cd.toInt()
        val blockLen = u64(data, cdI - 24)
        if (blockLen <= 0 || blockLen + 8 > cd) return emptyList()
        if (!data.copyOfRange(cdI - 16, cdI).contentEquals(SIG_BLOCK_MAGIC)) return emptyList()

        val pairsEnd = cdI - 24
        var pos = cdI - blockLen.toInt()
        val out = ArrayList<ByteArray>()
        while (pos + 8 <= pairsEnd) {
            val pairLen = u64(data, pos).toInt()
            if (pairLen < 4 || pos + 8 + pairLen > pairsEnd) break
            val id = u32(data, pos + 8)
            if (id == ID_V2 || id == ID_V3 || id == ID_V31) {
                out += certsFromPair(data.copyOfRange(pos + 12, pos + 8 + pairLen))
            }
            pos += 8 + pairLen
        }
        return out
    }

    private fun certsFromPair(pair: ByteArray): List<ByteArray> {
        val signers = lp(pair, 0)?.first ?: return emptyList()
        var pos = 0
        while (pos < signers.size) {
            val (signer, next) = lp(signers, pos) ?: return emptyList()
            pos = next
            val signedData = lp(signer, 0)?.first ?: return emptyList()
            val afterDigests = lp(signedData, 0)?.second ?: return emptyList()
            val certBlob = lp(signedData, afterDigests)?.first ?: return emptyList()

            val certs = ArrayList<ByteArray>()
            var q = 0
            while (q < certBlob.size) {
                val (der, after) = lp(certBlob, q) ?: return emptyList()
                q = after
                certs += MessageDigest.getInstance("SHA-256").digest(der)
            }
            if (certs.isNotEmpty()) return certs
        }
        return emptyList()
    }

    private fun lp(data: ByteArray, offset: Int): Pair<ByteArray, Int>? {
        if (offset < 0 || offset + 4 > data.size) return null
        val len = u32(data, offset).toInt()
        if (len < 0 || offset + 4 + len > data.size) return null
        val end = offset + 4 + len
        return data.copyOfRange(offset + 4, end) to end
    }

    private fun locateEocd(data: ByteArray): Int? {
        val floor = maxOf(0, data.size - 65_557)
        for (i in data.size - 22 downTo floor) {
            if (data[i] == 0x50.toByte() && data[i + 1] == 0x4B.toByte() &&
                data[i + 2] == 0x05.toByte() && data[i + 3] == 0x06.toByte()
            ) return i
        }
        return null
    }

    private fun u32(data: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFF_FFFFL

    private fun u64(data: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(data, offset, 8).order(ByteOrder.LITTLE_ENDIAN).long

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
