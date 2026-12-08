package com.tiantong.spark.core

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object Reflect {
    private val fieldIndex = ConcurrentHashMap<Class<*>, Map<String, Field>>()
    private val getterIndex = ConcurrentHashMap<Class<*>, Map<String, Method>>()
    private val bySignature = ConcurrentHashMap<String, Method>()

    fun field(
        holder: Any,
        name: String,
    ): Any? = fieldsOf(holder.javaClass)[name]?.let { runCatching { it.get(holder) }.getOrNull() }

    fun fields(
        holder: Any,
        names: List<String>,
    ): List<Pair<String, Any>> {
        val index = fieldsOf(holder.javaClass)
        return names.mapNotNull { key ->
            index[key]?.let { f -> runCatching { f.get(holder) }.getOrNull()?.let { key to it } }
        }
    }

    fun fieldsOf(clazz: Class<*>): Map<String, Field> =
        fieldIndex.getOrPut(clazz) {
            val collected = LinkedHashMap<String, Field>()
            var node: Class<*>? = clazz
            while (node != null && node != Any::class.java) {
                node.declaredFields.forEach { f ->
                    if (!Modifier.isStatic(f.modifiers)) {
                        f.isAccessible = true
                        collected.putIfAbsent(f.name, f)
                    }
                }
                node = node.superclass
            }
            collected
        }

    fun invoke(
        target: Any,
        name: String,
        vararg args: Any?,
    ): Any? {
        val signature = target.javaClass.name + "#" + name + "/" + args.size
        val method =
            bySignature[signature]
                ?: target.javaClass.methods
                    .firstOrNull { it.name == name && it.parameterCount == args.size }
                    ?.also { bySignature[signature] = it }
                ?: return null
        return runCatching { method.invoke(target, *args) }.getOrNull()
    }

    fun getter(
        holder: Any,
        name: String,
    ): Any? = getters(holder.javaClass)[name]?.let { runCatching { it.invoke(holder) }.getOrNull() }

    fun method(
        clazz: Class<*>,
        name: String,
        paramCount: Int? = null,
    ): Method? {
        if (paramCount == null) return getters(clazz)[name]
        return runCatching {
            clazz.methods.firstOrNull { it.name == name && it.parameterCount == paramCount }
        }.getOrNull()
    }

    fun valuesOf(holder: Any): List<Triple<String, Class<*>, Any?>> =
        fieldsOf(holder.javaClass).values.map { f ->
            Triple(f.name, f.type, runCatching { f.get(holder) }.getOrNull())
        }

    fun invokeOrThrow(
        holder: Any,
        name: String,
    ): Any {
        val method =
            holder.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
                ?: throw IllegalStateException("缺少无参方法: $name")
        return try {
            method.invoke(holder) ?: throw IllegalStateException("方法返回 null: $name")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw (e.cause ?: e)
        }
    }

    private fun getters(clazz: Class<*>): Map<String, Method> =
        getterIndex.getOrPut(clazz) {
            val collected = HashMap<String, Method>()
            clazz.methods.forEach { m ->
                if (m.parameterCount == 0) collected.putIfAbsent(m.name, m)
            }
            collected
        }
}
