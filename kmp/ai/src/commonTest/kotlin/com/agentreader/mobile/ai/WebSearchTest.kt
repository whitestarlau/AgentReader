package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebSearchTest {

    @Test
    fun tavilyParsesResults() = runTest {
        val body = """{"results":[{"title":"A","url":"https://a.test","content":"snippet a"}]}"""
        val client = HttpClient(
            MockEngine { respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) },
        )
        val backend = TavilyBackend(client, "key")
        val results = backend.search("query", 3)
        assertEquals(1, results.size)
        assertEquals("https://a.test", results.single().url)
    }

    @Test
    fun duckDuckGoParsesHtml() = runTest {
        val html = """
            <a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa&amp;rut=1">Example A</a>
            <a class="result__snippet" href="#">Snippet A</a>
        """.trimIndent()
        val client = HttpClient(
            MockEngine { respond(html, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html")) },
        )
        val results = DuckDuckGoBackend(client).search("q", 5)
        assertEquals(1, results.size)
        assertEquals("https://example.com/a", results.single().url)
        assertEquals("Example A", results.single().title)
        assertEquals("Snippet A", results.single().snippet)
    }

    @Test
    fun toolWrapsResultsAsUntrusted() = runTest {
        val backend = object : SearchBackend {
            override suspend fun search(query: String, limit: Int) = listOf(
                WebResult("Title", "https://x.test", "snippet"),
            )
        }
        val output = WebSearchTool(backend).execute("web_search", """{"query":"q"}""")
        assertTrue(output.contains("<untrusted_web_result"))
        assertTrue(output.contains("https://x.test"))
    }
}
