package com.tiantong.spark.tools.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object ToolToast {
    private const val TOAST_UTILS_CLASS = "com.aweme.im.platform.utils.ToastUtils"

    private val mainHandler = Handler(Looper.getMainLooper())

    private val toastMethodCache = ConcurrentHashMap<ClassLoader, Method?>()

    fun show(
        context: Context,
        message: String,
    ) {
        mainHandler.post {
            val appContext = context.applicationContext
            val method = toastMethodCache.computeIfAbsent(appContext.classLoader) { resolve(it) }
            if (method != null) {
                runCatching {
                    method.invoke(null, appContext, message)
                    return@post
                }
            }
            runCatching { Toast.makeText(appContext, message, Toast.LENGTH_LONG).show() }
        }
    }

    private fun resolve(classLoader: ClassLoader): Method? =
        runCatching {
            classLoader
                .loadClass(TOAST_UTILS_CLASS)
                .declaredMethods
                .firstOrNull {
                    Modifier.isStatic(it.modifiers) &&
                        it.parameterTypes.size == 2 &&
                        it.parameterTypes[0] == Context::class.java &&
                        it.parameterTypes[1] == String::class.java &&
                        it.returnType == Void.TYPE
                }?.apply { isAccessible = true }
        }.getOrNull()
}
