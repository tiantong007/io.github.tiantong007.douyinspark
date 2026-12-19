package com.tiantong.spark.tools.core

import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun unwrapStringified(element: JsonElement?): JsonElement? {
    if (element !is JsonPrimitive || !element.isString) return element
    val text = element.content.trim()
    if (!text.startsWith("{") && !text.startsWith("[")) return element
    return runCatching { Json.parseToJsonElement(text) }.getOrDefault(element)
}

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.stringArg(name: String): String? =
    (this?.get(name) as? JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.intArg(
    name: String,
    default: Int,
): Int = (this?.get(name) as? JsonPrimitive)?.content?.toIntOrNull() ?: default

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.boolArgOrNull(name: String): Boolean? =
    (this?.get(name) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull()

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.boolArg(
    name: String,
    default: Boolean,
): Boolean = (this?.get(name) as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: default

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.intArgOrNull(name: String): Int? =
    (this?.get(name) as? JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content?.toIntOrNull()

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.stringListArg(name: String): List<String> =
    (unwrapStringified(this?.get(name)) as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeUnless { p -> p is kotlinx.serialization.json.JsonNull }?.content }
        ?: emptyList()

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.stringListArgOrNull(name: String): List<String>? =
    (unwrapStringified(this?.get(name)) as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.takeUnless { p -> p is kotlinx.serialization.json.JsonNull }?.content }

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.nullableStringListArg(name: String): List<String?>? =
    (unwrapStringified(this?.get(name)) as? JsonArray)
        ?.map { element -> if (element is kotlinx.serialization.json.JsonNull) null else (element as? JsonPrimitive)?.content }

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.numberListArg(name: String): List<Number> =
    (unwrapStringified(this?.get(name)) as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content?.toNumberOrNull() }
        ?: emptyList()

internal fun Map<String, kotlinx.serialization.json.JsonElement>?.jsonArg(name: String): kotlinx.serialization.json.JsonElement? =
    unwrapStringified(this?.get(name))

private fun String.toNumberOrNull(): Number? = toLongOrNull() ?: toDoubleOrNull()

internal fun textResult(text: String): CallToolResult = CallToolResult(content = listOf(TextContent(text = text)))

internal fun errorResult(message: String): CallToolResult =
    textResult(
        org.json
            .JSONObject()
            .put("ok", false)
            .put("error", message)
            .toString(),
    )

internal class MissingArgException(val argName: String) : IllegalArgumentException("缺少 $argName 参数")

internal fun CallToolRequest.requiredArg(name: String): String =
    arguments.stringArg(name) ?: throw MissingArgException(name)

internal fun toolCall(block: () -> String): CallToolResult =
    runCatching(block).fold(
        onSuccess = { output ->
            val valid =
                runCatching {
                    org.json.JSONObject(output).has("ok")
                }.getOrDefault(false)
            if (valid) {
                textResult(output)
            } else {
                errorResult("内部输出未通过 JSON 校验（缺少 ok 字段）")
            }
        },
        onFailure = { errorResult(it.toString()) },
    )

internal suspend fun toolCallIo(block: () -> String): CallToolResult =
    withContext(Dispatchers.IO) { toolCall(block) }
