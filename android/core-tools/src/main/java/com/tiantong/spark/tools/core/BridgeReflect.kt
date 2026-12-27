package com.tiantong.spark.tools.core

import com.tiantong.spark.core.Reflect

internal object BridgeReflect {

    fun fieldList(target: Any?, name: String): List<*> =
        target?.let { (runCatching { Reflect.field(it, name) }.getOrNull() as? List<*>) } ?: emptyList<Any?>()

    fun pick(target: Any?, vararg names: String): Any? {
        if (target == null) return null
        for (name in names) {
            val value = runCatching { Reflect.field(target, name) }.getOrNull()
            if (value != null) return value
        }
        return null
    }

    fun blockingFirst(observable: Any?, requireMethod: Boolean = false): Any? {
        if (observable == null) {
            if (requireMethod) throw IllegalStateException("Observable 为空")
            return null
        }
        val method =
            observable.javaClass.methods.firstOrNull {
                it.name == "blockingFirst" && it.parameterCount == 0
            }
        if (method == null) {
            if (requireMethod) throw IllegalStateException("Observable 缺少 blockingFirst")
            return observable
        }
        return method.invoke(observable)
    }
}
