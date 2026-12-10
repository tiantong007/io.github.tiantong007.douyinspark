package com.tiantong.spark.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object DouToastHelper {
    private const val HOST_TOAST = "com.aweme.im.platform.utils.ToastUtils"

    private val uiThread = Handler(Looper.getMainLooper())

    private val resolved = ConcurrentHashMap<ClassLoader, Method?>()

    fun show(
        context: Context,
        message: String,
    ) {
        val app = context.applicationContext ?: context
        uiThread.post {
            runCatching {
                val hostToast = resolved.getOrPut(app.classLoader) { pick(app.classLoader) }
                val shownByHost = hostToast?.let { method ->
                    runCatching { method.invoke(null, app, message) }.isSuccess
                } ?: false
                if (!shownByHost) {
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun pick(loader: ClassLoader): Method? =
        runCatching {
            loader.loadClass(HOST_TOAST).declaredMethods.firstOrNull { candidate ->
                Modifier.isStatic(candidate.modifiers) &&
                    candidate.parameterTypes.contentEquals(arrayOf(Context::class.java, String::class.java)) &&
                    candidate.returnType == Void.TYPE
            }?.also { it.isAccessible = true }
        }.getOrNull()
}
