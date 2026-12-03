package com.tiantong.spark.tools.features.devtool.resolver

import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method

internal fun Class<*>.typeText(): String = if (isArray) "${componentType!!.typeText()}[]" else name

internal fun Executable.paramsText(): String = "(" + parameterTypes.joinToString(", ") { it.typeText() } + ")"

internal fun Method.signatureText(): String = "(" + parameterTypes.joinToString(", ") { it.typeText() } + ") -> " + returnType.typeText()

internal fun Constructor<*>.signatureText(): String = "(" + parameterTypes.joinToString(", ") { it.typeText() } + ")"

internal fun Executable.matchParams(spec: List<String>): Boolean {
    val types = parameterTypes
    if (types.size != spec.size) return false
    return types.indices.all { index -> typeMatches(types[index], spec[index]) }
}

internal fun typeMatches(
    type: Class<*>,
    spec: String,
): Boolean =
    when {
        type.isArray -> {
            val component = type.componentType!!
            spec == "${component.simpleName}[]" ||
                spec == "${component.name}[]" ||
                spec == type.name
        }

        else -> {
            spec == type.name || spec == type.simpleName
        }
    }

internal fun List<String>.matchTypeNames(spec: List<String>): Boolean {
    if (size != spec.size) return false
    return indices.all { index -> typeNameMatches(this[index], spec[index]) }
}

internal fun typeNameMatches(
    actual: String,
    spec: String,
): Boolean = actual == spec || actual.substringAfterLast('.') == spec.substringAfterLast('.')
