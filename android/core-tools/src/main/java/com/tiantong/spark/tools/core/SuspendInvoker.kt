package com.tiantong.spark.tools.core

import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.tiantong.spark.core.ModLog

object SuspendInvoker {

    private const val TIMEOUT_SEC = 30L

    fun invoke(
        method: Method,
        instance: Any?,
        args: List<Any?>,
    ): Any? {
        val classLoader = method.declaringClass.classLoader
        val continuationType = method.parameterTypes.last()

        val hostEmptyContext =
            runCatching {
                classLoader
                    ?.loadClass("kotlin.coroutines.EmptyCoroutineContext")
                    ?.getField("INSTANCE")
                    ?.get(null)
            }.getOrNull()

        var outcome: Any? = null
        val latch = CountDownLatch(1)

        val continuation =
            Proxy.newProxyInstance(
                continuationType.classLoader,
                arrayOf(continuationType),
            ) { _, m, a ->
                when (m.name) {
                    "resumeWith" -> {
                        outcome = a[0]
                        latch.countDown()
                        null
                    }

                    "getContext" -> {
                        hostEmptyContext
                    }

                    else -> {
                        null
                    }
                }
            }

        val direct =
            runCatching { method.invoke(instance, *args.toTypedArray(), continuation) }
                .getOrElse {
                    ModLog.e("挂起方法调用异常", it.cause ?: it)
                    return null
                }
        val suspended = direct is Enum<*> && direct.name == "COROUTINE_SUSPENDED"
        if (!suspended) return direct

        if (!latch.await(TIMEOUT_SEC, TimeUnit.SECONDS)) {
            ModLog.e("挂起调用超时")
            return null
        }
        return outcome
    }
}
