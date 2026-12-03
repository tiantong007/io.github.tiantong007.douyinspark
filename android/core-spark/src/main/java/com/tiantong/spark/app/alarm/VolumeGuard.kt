package com.tiantong.spark.app.alarm

import android.content.Context
import android.media.AudioManager

internal object VolumeGuard {
    private const val PREFS = "volume_guard"
    private const val KEY = "saved"

    private val STREAMS =
        intArrayOf(
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM,
            AudioManager.STREAM_SYSTEM,
        )

    fun mute(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (sp.getString(KEY, null) != null) return
            val map = STREAMS.associateWith { am.getStreamVolume(it) }
            sp.edit().putString(KEY, map.entries.joinToString(",") { "${it.key}=${it.value}" }).apply()
            STREAMS.forEach { runCatching { am.setStreamVolume(it, 0, 0) } }
        }
    }

    fun restore(context: Context) {
        runCatching {
            val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val text = sp.getString(KEY, null) ?: return
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            text.split(",").forEach { part ->
                val kv = part.split("=")
                if (kv.size == 2) {
                    val stream = kv[0].toIntOrNull()
                    val vol = kv[1].toIntOrNull()
                    if (stream != null && vol != null) runCatching { am.setStreamVolume(stream, vol, 0) }
                }
            }
            sp.edit().remove(KEY).apply()
        }
    }
}
