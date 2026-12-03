package com.tiantong.spark.tools.core

import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

object ToolRegistry {
    private val handlers = ConcurrentHashMap<String, suspend (CallToolRequest) -> CallToolResult>()

    fun register(
        name: String,
        handler: suspend (CallToolRequest) -> CallToolResult,
    ) {
        handlers[name] = handler
    }

    fun names(): List<String> = handlers.keys.sorted()

    suspend fun call(
        name: String,
        arguments: JsonObject?,
    ): CallToolResult? =
        handlers[name]?.invoke(
            CallToolRequest(CallToolRequestParams(name = name, arguments = arguments)),
        )
}

internal fun Server.addDouMcpTool(
    name: String,
    description: String,
    schema: ToolSchema? = null,
    handler: suspend (CallToolRequest) -> CallToolResult,
) {
    ToolRegistry.register(name, handler)
    if (schema != null) {
        addTool(name, description, schema) { request -> handler(request) }
    } else {
        addTool(name, description) { request -> handler(request) }
    }
}
