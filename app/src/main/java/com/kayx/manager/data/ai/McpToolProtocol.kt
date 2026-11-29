package com.kayx.manager.data.ai

import org.json.JSONArray
import org.json.JSONObject

/** Transport-neutral MCP (JSON-RPC 2.0) tools endpoint. Opens no socket or network listener. */
class McpToolProtocol(
    private val registry: AiToolRegistry,
    private val serverName: String = "kayx-local-tools",
    private val serverVersion: String = "1.0.0"
) {
    suspend fun handle(payload: String): String? {
        if (payload.length !in 1..MAX_MESSAGE_CHARS) return error(null, INVALID_REQUEST, "Invalid request")
        val request = try { JSONObject(payload) } catch (_: Exception) {
            return error(null, PARSE_ERROR, "Parse error")
        }
        if (request.optString("jsonrpc") != "2.0" || !request.has("method")) {
            return error(request.opt("id"), INVALID_REQUEST, "Invalid request")
        }
        val id = request.opt("id")
        val notification = !request.has("id")
        val method = request.optString("method")
        val params = request.optJSONObject("params") ?: JSONObject()
        val response = when (method) {
            "initialize" -> JSONObject()
                .put("protocolVersion", PROTOCOL_VERSION)
                .put("capabilities", JSONObject().put("tools", JSONObject()))
                .put("serverInfo", JSONObject().put("name", serverName).put("version", serverVersion))
            "notifications/initialized" -> return null
            "ping" -> JSONObject()
            "tools/list" -> JSONObject().put("tools", toolsList())
            "tools/call" -> callTool(params, id?.toString().orEmpty())
            else -> return if (notification) null else error(id, METHOD_NOT_FOUND, "Method not found")
        }
        return if (notification) null else JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("result", response)
            .toString()
    }

    private fun toolsList(): JSONArray = JSONArray().apply {
        registry.definitions().forEach { spec ->
            val properties = JSONObject()
            spec.parameters.forEach { (name, type) ->
                val property = JSONObject()
                when (type) {
                    is AiArgumentType.Text -> {
                        property.put("type", "string").put("maxLength", type.maxLength)
                        type.allowedValues?.let { property.put("enum", JSONArray(it.toList())) }
                    }
                    is AiArgumentType.Integer -> {
                        property.put("type", "integer")
                        if (type.min != Long.MIN_VALUE) property.put("minimum", type.min)
                        if (type.max != Long.MAX_VALUE) property.put("maximum", type.max)
                    }
                    is AiArgumentType.Decimal -> property.put("type", "number")
                        .put("minimum", type.min).put("maximum", type.max)
                    AiArgumentType.BooleanValue -> property.put("type", "boolean")
                }
                properties.put(name, property)
            }
            put(JSONObject()
                .put("name", spec.name)
                .put("description", spec.description)
                .put("inputSchema", JSONObject()
                    .put("type", "object")
                    .put("properties", properties)
                    .put("required", JSONArray(spec.required.toList()))
                    .put("additionalProperties", false)))
        }
    }

    private suspend fun callTool(params: JSONObject, requestId: String): JSONObject {
        val name = params.optString("name")
        val rawArgs = params.optJSONObject("arguments") ?: JSONObject()
        if (name.isBlank() || requestId.isBlank() || requestId.length > 128 ||
            rawArgs.length() > AiToolSpec.MAX_PARAMETERS
        ) return toolError("Invalid tool request")
        val arguments = linkedMapOf<String, Any?>()
        val keys = rawArgs.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = rawArgs.opt(key)
            arguments[key] = when (value) {
                JSONObject.NULL -> null
                is JSONObject, is JSONArray -> return toolError("Nested arguments are not supported")
                is Number -> if (value is Double || value is Float) value.toDouble() else value.toLong()
                is String, is Boolean -> value
                else -> return toolError("Invalid tool arguments")
            }
        }
        val result = registry.execute(
            AiToolCall(requestId, name, arguments),
            AiToolExecutionContext("mcp-$requestId".take(128))
        )
        return when (result) {
            is AiToolResult.Success -> JSONObject().put("content", JSONArray().put(
                JSONObject().put("type", "text").put("text", result.value)
            )).put("isError", false)
            is AiToolResult.Rejected -> toolError(result.reason)
            AiToolResult.PermissionDenied -> toolError("Permission denied")
            AiToolResult.ConfirmationRequired -> toolError("User confirmation required")
            AiToolResult.TimedOut -> toolError("Tool timed out")
            AiToolResult.Failed -> toolError("Tool execution failed")
        }
    }

    private fun toolError(message: String) = JSONObject()
        .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", message)))
        .put("isError", true)

    private fun error(id: Any?, code: Int, message: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id ?: JSONObject.NULL)
            .put("error", JSONObject().put("code", code).put("message", message)).toString()

    companion object {
        const val PROTOCOL_VERSION = "2024-11-05"
        const val MAX_MESSAGE_CHARS = 64 * 1024
        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
    }
}
