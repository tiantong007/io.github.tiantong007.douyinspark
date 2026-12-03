package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HostTrace {
    private const val MAX_LINES = 60

    private val lines = mutableListOf<String>()
    private val format = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

    @Synchronized
    fun start(
        context: Context,
        text: String,
    ) {
        if (lines.isNotEmpty()) {
            lines += "──── 新一轮 ────"
            while (lines.size > MAX_LINES) lines.removeAt(0)
        }
        add(context, text)
    }

    @Synchronized
    fun add(
        context: Context,
        text: String,
    ) {
        lines += format.format(Date()) + "  " + redact(text)
        while (lines.size > MAX_LINES) lines.removeAt(0)
        ConfigClient.note(context, lines.joinToString("\n"), System.currentTimeMillis())
    }

    private fun redact(text: String): String = text.replace(Regex("[0-9]{7,}"), "***")
}
