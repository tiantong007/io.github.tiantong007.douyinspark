package com.tiantong.spark.core

import android.util.Log
import io.github.libxposed.api.XposedInterface

object ModLog {
    private const val TAG = "SparkCC"

    @Volatile
    private var xposed: XposedInterface? = null

    fun bind(module: XposedInterface) {
        xposed = module
    }

    fun i(message: String) = dispatch(Log.INFO, message, null)

    fun w(message: String) = dispatch(Log.WARN, message, null)

    fun w(
        message: String,
        error: Throwable,
    ) = dispatch(Log.WARN, message, error)

    fun e(message: String) = dispatch(Log.ERROR, message, null)

    fun e(
        message: String,
        error: Throwable,
    ) = dispatch(Log.ERROR, message, error)

    private fun dispatch(
        priority: Int,
        message: String,
        error: Throwable?,
    ) {
        val module = xposed
        if (module != null) {
            if (error != null) {
                module.log(priority, TAG, message, error)
            } else {
                module.log(priority, TAG, message)
            }
        } else {

            if (error != null) {
                Log.println(priority, TAG, message + "\n" + Log.getStackTraceString(error))
            } else {
                Log.println(priority, TAG, message)
            }
        }
    }
}
