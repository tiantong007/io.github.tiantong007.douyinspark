package com.tiantong.spark.core

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object Reflect {
    private val fieldsByClass = ConcurrentHashMap<Class<*>, Map<String, Field>>()
    private val methodsByClass = ConcurrentHashMap<Class<*>, Map<String, Method>>()
    private val sigCache = ConcurrentHashMap<String, Method>()

    fun field(
        holder: Any,
        name: String,
    ): Any? {
        val field = fieldsOf(holder.javaClass)[name] ?: return null
        return runCatching { field.get(holder) }.getOrNull()
    }

    fun fields(
        holder: Any,
        names: List<String>,
    ): List<Pair<String, Any>> {
        val map = fieldsOf(holder.javaClass)
        val result = ArrayList<Pair<String, Any>>(names.size)
        for (name in names) {
            val field = map[name] ?: continue
            runCatching { field.get(holder) }.getOrNull()?.let { result.add(name to it) }
        }
        return result
    }

    fun fieldsOf(clazz: Class<*>): Map<String, Field> =
        fieldsByClass.computeIfAbsent(clazz) { target ->

            val map = LinkedHashMap<String, Field>()
            var current: Class<*>? = target
            while (current != null && current != Any::class.java) {
                for (field in current.declaredFields) {
                    if (Modifier.isStatic(field.modifiers)) continue
                    field.isAccessible = true
                    map.putIfAbsent(field.name, field)
                }
                current = current.superclass
            }
            map
        }

    fun invoke(
        target: Any,
        name: String,
        vararg args: Any?,
    ): Any? {
        val clazz = target.javaClass
        val key = clazz.name + "#" + name + "/" + args.size
        val method =
            sigCache[key] ?: clazz.methods
                .firstOrNull { it.name == name && it.parameterCount == args.size }
                ?.also { sigCache[key] = it }
                ?: return null
        return runCatching { method.invoke(target, *args) }.getOrNull()
    }

    fun getter(
        holder: Any,
        name: String,
    ): Any? {
        val method = methodsOf(holder.javaClass)[name] ?: return null
        return runCatching { method.invoke(holder) }.getOrNull()
    }

    fun method(
        clazz: Class<*>,
        name: String,
        paramCount: Int? = null,
    ): Method? {
        if (paramCount == null) return methodsOf(clazz)[name]
        return runCatching {
            clazz.methods.firstOrNull { it.name == name && it.parameterCount == paramCount }
        }.getOrNull()
    }

    fun valuesOf(holder: Any): List<Triple<String, Class<*>, Any?>> =
        fieldsOf(holder.javaClass).values.map { field ->
            Triple(field.name, field.type, runCatching { field.get(holder) }.getOrNull())
        }

    fun invokeOrThrow(
        holder: Any,
        name: String,
    ): Any {
        val method =
            holder.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
                ?: throw IllegalStateException("方法不存在: $name")
        return try {
            method.invoke(holder) ?: throw IllegalStateException("$name 返回 null")
        } catch (e: java.lang.reflect.InvocationTargetException) {
            throw (e.cause ?: e)
        }
    }

    private fun methodsOf(clazz: Class<*>): Map<String, Method> =
        methodsByClass.computeIfAbsent(clazz) { target ->
            val map = HashMap<String, Method>()
            for (method in target.methods) {
                if (method.parameterCount != 0) continue
                map.putIfAbsent(method.name, method)
            }
            map
        }
}
