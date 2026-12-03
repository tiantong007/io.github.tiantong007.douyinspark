package com.tiantong.spark.tools.core

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal fun inputSchema(
    properties: Map<String, JsonObject>,
    required: List<String> = emptyList(),
): ToolSchema = ToolSchema(null, JsonObject(properties), required.ifEmpty { null })

internal fun stringProp(): JsonObject = buildJsonObject { put("type", "string") }

internal fun intProp(): JsonObject = buildJsonObject { put("type", "integer") }

internal fun boolProp(): JsonObject = buildJsonObject { put("type", "boolean") }

internal fun anyProp(): JsonObject = JsonObject(emptyMap())

internal fun objectProp(): JsonObject = buildJsonObject { put("type", "object") }

internal fun stringArrayProp(nullableItems: Boolean = false): JsonObject =
    buildJsonObject {
        put("type", "array")
        put(
            "items",
            if (nullableItems) {
                buildJsonObject {
                    put(
                        "type",
                        buildJsonArray {
                            add(JsonPrimitive("string"))
                            add(JsonPrimitive("null"))
                        },
                    )
                }
            } else {
                buildJsonObject { put("type", "string") }
            },
        )
    }

internal fun anyArrayProp(): JsonObject =
    buildJsonObject {
        put("type", "array")
        put("items", JsonObject(emptyMap()))
    }

internal fun numberArrayProp(): JsonObject =
    buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject { put("type", "number") })
    }
