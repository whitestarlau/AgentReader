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

class OpenAiProviderTest {

    private fun sse(vararg chunks: String): String = chunks.joinToString("") { it + "\n\n" }

    @Test
    fun parsesTextToolCallsUsageAndDone() = runTest {
        val stream = sse(
            """data: {"choices":[{"delta":{"content":"Hel"}}]}""",
            """data: {"choices":[{"delta":{"content":"lo"}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"read_page","arguments":"{\"page\":"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"1}"}}]}}]}""",
            """data: {"choices":[],"usage":{"prompt_tokens":10,"completion_tokens":5}}""",
            """data: [DONE]""",
        )
        val client = HttpClient(
            MockEngine { respond(stream, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream")) },
        )
        val provider = OpenAiProvider(client, AiConfig("https://api.test/v1", "key", "model"))
        val events = provider.stream("model", listOf(ChatMessage("user", "hi")), emptyList()).toList()

        val text = events.filterIsInstance<ProviderEvent.Text>().joinToString("") { it.delta }
        assertEquals("Hello", text)
        val deltas = events.filterIsInstance<ProviderEvent.ToolCallDelta>()
        assertEquals("call_1", deltas.first().id)
        assertEquals("read_page", deltas.first().name)
        assertEquals("{\"page\":1}", deltas.joinToString("") { it.argumentsDelta ?: "" })
        assertEquals(ProviderEvent.Usage(10, 5), events.filterIsInstance<ProviderEvent.Usage>().last())
        assertTrue(events.last() is ProviderEvent.Done)
    }

    @Test
    fun theSessionHeaderIsSentWhenThereIsAConversation() = runTest {
        var session: String? = null
        val client = HttpClient(
            MockEngine { request ->
                session = request.headers["x-opencode-session"]
                respond(sse("""data: [DONE]"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            },
        )
        val provider = OpenAiProvider(client, AiConfig("https://opencode.ai/zen/go/v1", "key", "model"))
        provider.stream("model", listOf(ChatMessage("user", "hi")), emptyList(), sessionId = "conv-1").toList()

        // Without this the OpenCode gateways answer 400: "missing x-opencode-session".
        assertEquals("conv-1", session)
    }

    @Test
    fun noSessionHeaderWithoutAConversation() = runTest {
        var session: String? = "unset"
        val client = HttpClient(
            MockEngine { request ->
                session = request.headers["x-opencode-session"]
                respond(sse("""data: [DONE]"""), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
            },
        )
        val provider = OpenAiProvider(client, AiConfig("https://api.openai.com/v1", "key", "model"))
        provider.stream("model", listOf(ChatMessage("user", "hi")), emptyList()).toList()

        assertEquals(null, session)
    }

    @Test
    fun aKeyWithANewlineFailsAsAnAiExceptionNotAHeaderCrash() = runTest {
        // Before this guard the HTTP client threw IllegalArgumentException while building the
        // request, which surfaced as "contains illegal character '\n'" instead of a useful message.
        val client = HttpClient(MockEngine { respond(sse("""data: [DONE]"""), HttpStatusCode.OK) })
        val provider = OpenAiProvider(
            client,
            AiConfig("https://api.openai.com/v1", "HTTP 400: missing x-opencode-session\ndocs/console/go/", "model"),
        )
        val failure = runCatching {
            provider.stream("model", listOf(ChatMessage("user", "hi")), emptyList()).toList()
        }.exceptionOrNull()

        assertTrue(failure is AiException, "expected AiException, got $failure")
        assertTrue(failure.message!!.contains("不是密钥"), failure.message)
    }

    @Test
    fun httpErrorBecomesAnException() = runTest {
        val client = HttpClient(MockEngine { respond("nope", HttpStatusCode.Unauthorized) })
        val provider = OpenAiProvider(client, AiConfig("https://api.test/v1", "bad", "model"))
        val error = runCatching { provider.stream("model", emptyList(), emptyList()).toList() }.exceptionOrNull()
        assertTrue(error is AiException)
    }
}
