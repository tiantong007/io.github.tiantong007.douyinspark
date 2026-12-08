package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HostTrace {
    private const val CAPACITY = 60
    private const val SEPARATOR = "──── 新一轮 ────"
    private val NUMBER_RUN = Regex("[0-9]{7,}")

    private val clock = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    private val buffer = ArrayDeque<String>(CAPACITY + 1)

    @Synchronized
    fun start(
        context: Context,
        text: String,
    ) {
        if (buffer.isNotEmpty()) append(SEPARATOR)
        append(clock.format(Date()) + "  " + mask(text))
        persist(context)
    }

    @Synchronized
    fun add(
        context: Context,
        text: String,
    ) {
        append(clock.format(Date()) + "  " + mask(text))
        persist(context)
    }

    private fun append(line: String) {
        buffer.addLast(line)
        while (buffer.size > CAPACITY) buffer.removeFirst()
    }

    private fun persist(context: Context) {
        ConfigClient.note(context, buffer.joinToString("\n"), System.currentTimeMillis())
    }

    private fun mask(text: String): String = text.replace(NUMBER_RUN, "***")
}
