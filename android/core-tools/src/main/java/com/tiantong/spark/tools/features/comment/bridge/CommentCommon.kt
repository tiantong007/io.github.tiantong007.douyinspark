package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.core.ModLog
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal object CommentCommon {
    const val FIELD_ANNOTATION = "retrofit2.http.Field"
    const val TIMEOUT_SEC = 30L

    fun fieldIndexes(method: Method): Map<String, Int> {
        val indexes = HashMap<String, Int>()
        method.parameterAnnotations.forEachIndexed { index, annotations ->
            val field = annotations.firstOrNull { it.annotationClass.java.name == FIELD_ANNOTATION } ?: return@forEachIndexed
            indexes[field.annotationClass.java.getMethod("value").invoke(field) as String] = index
        }
        return indexes
    }

    fun buildArgs(
        method: Method,
        values: Map<String, Any?>,
        indexes: Map<String, Int> = fieldIndexes(method),
    ): Array<Any?> {
        val types = method.parameterTypes
        val args = arrayOfNulls<Any?>(types.size)
        for ((name, value) in values) {
            val index = indexes[name] ?: throw IllegalStateException("接口无此字段: $name")
            args[index] = value
        }
        for (i in types.indices) {
            if (args[i] != null) continue
            args[i] =
                when (types[i]) {
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Float::class.javaPrimitiveType -> 0f
                    Double::class.javaPrimitiveType -> 0.0
                    Boolean::class.javaPrimitiveType -> false
                    else -> null
                }
        }
        return args
    }

    fun awaitObservable(
        observable: Any,
        label: String,
    ): Any? {
        val latch = CountDownLatch(1)
        val result = arrayOfNulls<Any>(1)
        val failure = arrayOfNulls<Throwable>(1)
        val subscribe =
            observable.javaClass.methods.firstOrNull { it.name == "subscribe" && it.parameterCount == 2 }
                ?: observable.javaClass.methods.firstOrNull { it.name == "subscribe" && it.parameterCount == 1 }
                ?: throw IllegalStateException("Observable 订阅方法未找到")
        val consumerClass =
            Class.forName("io.reactivex.functions.Consumer", false, observable.javaClass.classLoader)
        val onNext =
            java.lang.reflect.Proxy.newProxyInstance(consumerClass.classLoader, arrayOf(consumerClass)) { _, _, a ->
                result[0] = a?.firstOrNull()
                latch.countDown()
                null
            }
        val onError =
            java.lang.reflect.Proxy.newProxyInstance(consumerClass.classLoader, arrayOf(consumerClass)) { _, _, a ->
                failure[0] = a?.firstOrNull() as? Throwable
                latch.countDown()
                null
            }
        if (subscribe.parameterCount == 2) {
            subscribe.invoke(observable, onNext, onError)
        } else {
            subscribe.invoke(observable, onNext)
        }
        if (!latch.await(TIMEOUT_SEC, TimeUnit.SECONDS)) {
            ModLog.w("$label 等待超时")
            return null
        }
        failure[0]?.let { throw it }
        return result[0]
    }
}
