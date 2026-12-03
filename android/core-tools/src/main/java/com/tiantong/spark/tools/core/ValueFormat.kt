package com.tiantong.spark.tools.core

import org.json.JSONObject

object ValueFormat {

    fun describe(value: Any?): String =
        when (value) {
            null -> {
                "null"
            }

            is String -> {
                "\"$value\""
            }

            is Char, is Boolean, is Number -> {
                value.toString()
            }

            is Class<*> -> {
                "${value.name} (Class)"
            }

            else -> {
                val text = runCatching { value.toString() }.getOrElse { "<toString 异常: ${it.javaClass.simpleName}>" }
                "${value.javaClass.name}@${Integer.toHexString(System.identityHashCode(value))} $text"
            }
        }

    fun described(value: Any?): Pair<Any?, String> {
        val text = describe(value)
        val safe =
            when (value) {
                null -> JSONObject.NULL
                is String, is Boolean, is Int, is Long, is Double, is Float -> value
                is Char, is Number -> value.toString()
                else -> text
            }
        return safe to text
    }

    fun jsonSafe(value: Any?): Any? =
        when (value) {
            null -> {
                JSONObject.NULL
            }

            is String, is Boolean, is Int, is Long, is Double, is Float -> {
                value
            }

            is Char -> {
                value.toString()
            }

            is Number -> {
                value.toString()
            }

            else -> {
                describe(value)
            }
        }
}
