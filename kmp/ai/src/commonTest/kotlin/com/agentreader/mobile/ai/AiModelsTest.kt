package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.http.HttpHeaders
import io.ktor.http.ContentType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The model picker reads the provider's own `/models`. Two things matter: the request carries the
 * credentials it has (none for the public OpenCode listing), and non-chat entries are dropped —
 * a chat picker full of `text-embedding-3-small` is worse than a short list.
 */
class AiModelsTest {

    private val openCodeShape = """
        {"object":"list","data":[
          {"id":"deepseek-v4.1-flash","type":"chat","name":"DeepSeek V4.1 Flash"},
          {"id":"claude-sonnet-5","type":"chat"},
          {"id":"text-embedding-3-small","type":"embedding"},
          {"id":"grok-imagine-video-1.5","type":"video"},
          {"id":"gemini-decision-1","type":"decision"},
          {"id":"deepseek-v4.1-flash","type":"chat"}
        ]}
    """.trimIndent()

    @Test
    fun onlyChatModelsSurviveAndDuplicatesCollapse() {
        assertEquals(listOf("deepseek-v4.1-flash", "claude-sonnet-5"), parseModelIds(openCodeShape))
    }

    @Test
    fun plainOpenAiBodiesHaveNoTypeFieldAndAreKept() {
        val body = """{"object":"list","data":[{"id":"gpt-5.1"},{"id":"gpt-4o-mini"}]}"""
        assertEquals(listOf("gpt-5.1", "gpt-4o-mini"), parseModelIds(body))
    }

    @Test
    fun aBodyWithoutDataIsReportedInsteadOfReturningNothing() {
        val failure = runCatching { parseModelIds("""{"error":"nope"}""") }.exceptionOrNull()
        assertTrue(failure is AiException, "expected AiException, got $failure")
        assertTrue(failure.message!!.contains("模型列表"), failure.message)
    }

    @Test
    fun theRequestUsesTheKeyWhenThereIsOne() = runTest {
        var authorization: String? = null
        val client = HttpClient(
            MockEngine { request ->
                authorization = request.headers[HttpHeaders.Authorization]
                respond(openCodeShape, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        fetchModelIdsWith(client, AiConfig("https://opencode.ai/zen/go/v1", "sk-test", "mimo-v2.6-flash"))
        assertEquals("Bearer sk-test", authorization)
    }

    @Test
    fun anAnonymousRequestSendsNoAuthorizationHeader() = runTest {
        var authorization: String? = "unset"
        val client = HttpClient(
            MockEngine { request ->
                authorization = request.headers[HttpHeaders.Authorization]
                respond(openCodeShape, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
        // The OpenCode listing is public; that is what lets the picker fill itself before a key.
        fetchModelIdsWith(client, AiConfig("https://opencode.ai/zen/go/v1", "", "mimo-v2.6-flash"))
        assertEquals(null, authorization)
    }

    @Test
    fun anthropicUsesItsOwnAuthHeaders() = runTest {
        var apiKey: String? = null
        var version: String? = null
        val client = HttpClient(
            MockEngine { request ->
                apiKey = request.headers["x-api-key"]
                version = request.headers["anthropic-version"]
                respond("""{"data":[{"id":"claude-sonnet-4-6"}]}""", HttpStatusCode.OK)
            },
        )
        val ids = fetchModelIdsWith(client, AiConfig("https://api.anthropic.com/v1", "sk-ant", "claude", api = "anthropic"))
        assertEquals(listOf("claude-sonnet-4-6"), ids)
        assertEquals("sk-ant", apiKey)
        assertEquals("2023-06-01", version)
    }

    @Test
    fun aRefusedListingExplainsItself() = runTest {
        val client = HttpClient(
            MockEngine {
                respond(
                    """{"error":{"message":"Authentication Fails"}}""",
                    HttpStatusCode.Unauthorized,
                    headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        )
        val failure = runCatching {
            fetchModelIdsWith(client, AiConfig("https://api.deepseek.com/v1", "bad", "deepseek-chat"))
        }.exceptionOrNull()
        assertTrue(failure is AiException, "expected AiException, got $failure")
        assertTrue(failure.message!!.contains("401"), failure.message)
        assertTrue(failure.message!!.contains("Authentication Fails"), failure.message)
    }
}
