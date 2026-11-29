package com.kayx.manager.data.ai

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class McpToolProtocolTest {
    private class Echo : KayXAiTool {
        override val spec = AiToolSpec(
            "echo_text", "Echo safe text",
            mapOf("text" to AiArgumentType.Text(64)),
            required = setOf("text")
        )
        override suspend fun execute(arguments: Map<String, Any?>, context: AiToolExecutionContext) =
            arguments.getValue("text") as String
    }

    private fun protocol() = McpToolProtocol(AiToolRegistry(
        listOf(Echo()),
        AiToolPermissionGate { true },
        AiDestructiveConfirmation { _, _ -> false }
    ))

    @Test fun initializeAdvertisesToolsCapability() = runBlocking {
        val result = JSONObject(protocol().handle(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}"""
        )!!)
        assertEquals("2.0", result.getString("jsonrpc"))
        assertEquals("2024-11-05", result.getJSONObject("result").getString("protocolVersion"))
        assertTrue(result.getJSONObject("result").getJSONObject("capabilities").has("tools"))
    }

    @Test fun listsOnlyRegisteredTools() = runBlocking {
        val result = JSONObject(protocol().handle(
            """{"jsonrpc":"2.0","id":2,"method":"tools/list"}"""
        )!!)
        val tools = result.getJSONObject("result").getJSONArray("tools")
        assertEquals(1, tools.length())
        assertEquals("echo_text", tools.getJSONObject(0).getString("name"))
    }

    @Test fun callsRegisteredToolThroughPermissionGate() = runBlocking {
        val result = JSONObject(protocol().handle(
            """{"jsonrpc":"2.0","id":"call-1","method":"tools/call","params":{"name":"echo_text","arguments":{"text":"hello"}}}"""
        )!!)
        val content = result.getJSONObject("result").getJSONArray("content")
        assertFalse(result.getJSONObject("result").getBoolean("isError"))
        assertEquals("hello", content.getJSONObject(0).getString("text"))
    }

    @Test fun rejectsMalformedAndUnknownMethods() = runBlocking {
        assertEquals(McpToolProtocol.PARSE_ERROR,
            JSONObject(protocol().handle("{")!!).getJSONObject("error").getInt("code"))
        assertEquals(McpToolProtocol.METHOD_NOT_FOUND,
            JSONObject(protocol().handle(
                """{"jsonrpc":"2.0","id":3,"method":"unknown"}"""
            )!!).getJSONObject("error").getInt("code"))
    }

    @Test fun enforcesPayloadLimit() = runBlocking {
        val response = JSONObject(protocol().handle("x".repeat(McpToolProtocol.MAX_MESSAGE_CHARS + 1))!!)
        assertEquals(McpToolProtocol.INVALID_REQUEST, response.getJSONObject("error").getInt("code"))
    }

    @Test fun notificationsDoNotProduceResponses() = runBlocking {
        assertNull(protocol().handle(
            """{"jsonrpc":"2.0","method":"notifications/initialized"}"""
        ))
    }
}
