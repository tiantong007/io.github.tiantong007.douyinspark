package com.tiantong.spark.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

object ModLog {
    private const val CHANNEL = "SparkCC"

    @Volatile
    private var sink: XposedInterface? = null

    fun bind(module: XposedInterface) {
        sink = module
    }

    fun i(message: String) {
        write(Log.INFO, message, null)
    }

    fun w(message: String) {
        write(Log.WARN, message, null)
    }

    fun w(
        message: String,
        error: Throwable,
    ) {
        write(Log.WARN, message, error)
    }

    fun e(message: String) {
        write(Log.ERROR, message, null)
    }

    fun e(
        message: String,
        error: Throwable,
    ) {
        write(Log.ERROR, message, error)
    }

    private fun write(
        level: Int,
        message: String,
        error: Throwable?,
    ) {
        val target = sink
        if (target != null) {
            if (error == null) {
                target.log(level, CHANNEL, message)
            } else {
                target.log(level, CHANNEL, message, error)
            }
            return
        }
        val rendered = if (error == null) message else message + "\n" + Log.getStackTraceString(error)
        Log.println(level, CHANNEL, rendered)
    }
}
