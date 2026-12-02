package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnthropicProviderTest {

    @Test
    fun parsesTextAndStop() = runTest {
        val stream = """
            event: message_start
            data: {"type":"message_start","message":{"usage":{"input_tokens":3}}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hi"}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":2}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent()
        val client = HttpClient(
            MockEngine { respond(stream, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream")) },
        )
        val provider = AnthropicProvider(client, AiConfig("https://api.anthropic.test/v1", "key", "claude", "anthropic"))
        val events = provider.stream("claude", listOf(ChatMessage("user", "hi")), emptyList()).toList()

        assertEquals("Hi", events.filterIsInstance<ProviderEvent.Text>().joinToString("") { it.delta })
        val done = events.last() as ProviderEvent.Done
        assertEquals("end_turn", done.stopReason)
    }

    @Test
    fun parsesToolUseBlocks() = runTest {
        val stream = """
            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"tu_1","name":"read_page"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"page\":2}"}}

            event: message_stop
            data: {"type":"message_stop"}

        """.trimIndent()
        val client = HttpClient(
            MockEngine { respond(stream, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream")) },
        )
        val provider = AnthropicProvider(client, AiConfig("https://api.anthropic.test/v1", "key", "claude", "anthropic"))
        val events = provider.stream("claude", listOf(ChatMessage("user", "hi")), emptyList()).toList()

        val deltas = events.filterIsInstance<ProviderEvent.ToolCallDelta>()
        assertEquals("tu_1", deltas.first().id)
        assertEquals("read_page", deltas.first().name)
        assertTrue(deltas.any { it.argumentsDelta == "{\"page\":2}" })
    }
}
