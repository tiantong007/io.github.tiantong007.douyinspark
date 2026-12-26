package com.tiantong.spark.host.im

import com.tiantong.spark.core.Reflect
import java.lang.reflect.Field

object ImUserRequestFactory {
    private const val SCENE = "CACHE_DB_NET"

    fun builderType(
        requestType: Class<*>?,
        classLoader: ClassLoader,
    ): Class<*>? {
        if (requestType == null) return null
        return runCatching { Class.forName("${requestType.name}\$Builder", false, classLoader) }.getOrNull()
    }

    fun buildWithBuilder(
        requestType: Class<*>,
        builderType: Class<*>?,
        uid: String,
    ): Any? {
        val type = builderType ?: return null
        return runCatching {
            val builder = type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            type.getMethod("setUid", String::class.java).invoke(builder, uid)
            runCatching { type.getMethod("setSource", String::class.java).invoke(builder, "spark") }
            val sceneMethod = type.methods.firstOrNull { it.name == "setScene" && it.parameterCount == 1 }
            if (sceneMethod != null) {
                val scene =
                    sceneMethod.parameterTypes[0].enumConstants
                        ?.firstOrNull { (it as Enum<*>).name == SCENE }
                if (scene != null) sceneMethod.invoke(builder, scene)
            }
            type.getMethod("build").invoke(builder).takeIf { requestType.isInstance(it) }
        }.getOrNull()
    }

    fun uidFields(requestType: Class<*>): List<Field> =
        Reflect.fieldsOf(requestType).values.filter { it.type == String::class.java }

    fun sceneField(requestType: Class<*>): Field? =
        Reflect.fieldsOf(requestType).values.firstOrNull { field ->
            field.type.isEnum && field.type.enumConstants?.any { (it as Enum<*>).name == SCENE } == true
        }

    fun buildLegacy(
        requestType: Class<*>,
        uidField: Field,
        sceneField: Field?,
        uid: String,
    ): Any? =
        runCatching {
            val request = requestType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            uidField.set(request, uid)
            sceneField?.let { field ->
                field.type.enumConstants
                    ?.firstOrNull { (it as Enum<*>).name == SCENE }
                    ?.let { field.set(request, it) }
            }
            request
        }.getOrNull()
}
