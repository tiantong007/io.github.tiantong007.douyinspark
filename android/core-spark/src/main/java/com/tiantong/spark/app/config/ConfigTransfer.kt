package com.tiantong.spark.app.config

import android.os.Bundle
import android.os.SharedMemory
import com.tiantong.spark.app.provider.ConfigContract

@Suppress("DEPRECATION")
internal object ConfigTransfer {
    private const val MEMORY = "rosterMemory"
    private const val BYTES = "rosterBytes"
    private const val NEGOTIATE = "rosterTransfer"
    private const val INLINE_CHARS = 96 * 1024

    fun send(text: String, extras: Bundle, call: (Bundle) -> Bundle?): Bundle? {
        if (text.length <= INLINE_CHARS) {
            extras.putString(ConfigContract.KEY_JSON, text)
            return call(extras)
        }
        val bytes = text.toByteArray()
        return SharedMemory.create("spark-config", bytes.size).use { memory ->
            write(memory, bytes)
            extras.putParcelable(MEMORY, memory)
            call(extras)
        }
    }

    fun receive(extras: Bundle?): String? {
        extras ?: return null
        extras.getString(ConfigContract.KEY_JSON)?.let { return it }
        return extras.getParcelable<SharedMemory>(MEMORY)?.use { read(it, it.size) }
    }

    fun request(call: (Bundle) -> Bundle?): String? {
        val extras = Bundle().apply { putBoolean(NEGOTIATE, true) }
        val first = call(extras) ?: return null
        first.getString(ConfigContract.KEY_JSON)?.let { return it }
        var size = first.getInt(BYTES)
        repeat(3) {
            if (size <= 0) return null
            SharedMemory.create("spark-read", size + 65536).use { memory ->
                extras.putParcelable(MEMORY, memory)
                val reply = call(extras) ?: return null
                size = reply.getInt(BYTES)
                if (size in 1..memory.size) return read(memory, size)
            }
        }
        return null
    }

    fun reply(text: String, extras: Bundle?): Bundle = Bundle().apply {
        putBoolean(ConfigContract.KEY_OK, true)
        val memory = extras?.getParcelable<SharedMemory>(MEMORY)
        if (memory == null && (extras?.getBoolean(NEGOTIATE) != true || text.length <= INLINE_CHARS)) {
            putString(ConfigContract.KEY_JSON, text)
        } else {
            val bytes = text.toByteArray()
            putInt(BYTES, bytes.size)
            memory?.use { if (it.size >= bytes.size) write(it, bytes) }
        }
    }

    private fun write(memory: SharedMemory, bytes: ByteArray) {
        val buffer = memory.mapReadWrite()
        try {
            buffer.put(bytes)
        } finally {
            SharedMemory.unmap(buffer)
        }
    }

    private fun read(memory: SharedMemory, size: Int): String {
        val buffer = memory.mapReadOnly()
        try {
            val bytes = ByteArray(size)
            buffer.get(bytes)
            return String(bytes, Charsets.UTF_8)
        } finally {
            SharedMemory.unmap(buffer)
        }
    }
}
