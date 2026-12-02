package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebDavBackendTest {

    private val base = "https://dav.test/dav"
    private val xml = """<?xml version="1.0" encoding="utf-8"?>
        <D:multistatus xmlns:D="DAV:">
          <D:response><D:href>/dav/AgentReader/state/</D:href>
            <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
          </D:response>
          <D:response><D:href>/dav/AgentReader/state/abc.json</D:href>
            <D:propstat><D:prop><D:getcontentlength>42</D:getcontentlength>
              <D:getetag>"v1"</D:getetag><D:resourcetype/></D:prop></D:propstat>
          </D:response>
          <D:response><D:href>/dav/AgentReader/books/%E4%B9%A6%20%5Babc%5D.epub</D:href>
            <D:propstat><D:prop><D:getcontentlength>7</D:getcontentlength><D:resourcetype/></D:prop></D:propstat>
          </D:response>
        </D:multistatus>""".trimIndent()

    @Test
    fun listSendsPropfindWithDepthAndParsesRelativePaths() = runTest {
        var captured: HttpRequestData? = null
        val client = HttpClient(
            MockEngine { request ->
                captured = request
                respond(xml, HttpStatusCode.MultiStatus, headersOf(HttpHeaders.ContentType, "application/xml"))
            },
        )
        val backend = WebDavBackend(client, base, "AgentReader", username = "u", password = "p")
        val entries = backend.list("state")

        assertEquals(HttpMethod("PROPFIND"), captured!!.method)
        assertEquals("https://dav.test/dav/AgentReader/state", captured!!.url.toString())
        assertEquals("1", captured!!.headers["Depth"])
        assertEquals("Basic dTpw", captured!!.headers[HttpHeaders.Authorization])

        assertEquals(2, entries.size)
        assertEquals("state/abc.json", entries[0].path)
        assertEquals(42L, entries[0].size)
        assertEquals("v1", entries[0].etag)
        assertEquals("books/书 [abc].epub", entries[1].path)
        assertTrue(entries.none { it.path.isEmpty() || it.path == "state" })
    }

    @Test
    fun putSendsConditionalHeadersAndReturnsEtag() = runTest {
        var captured: HttpRequestData? = null
        val client = HttpClient(
            MockEngine { request ->
                captured = request
                respond("", HttpStatusCode.Created, headersOf(HttpHeaders.ETag, "\"e2\""))
            },
        )
        val backend = WebDavBackend(client, base)
        val etag = backend.put("state/abc.json", byteArrayOf(1, 2, 3), ifMatch = "\"e1\"")

        assertEquals(HttpMethod.Put, captured!!.method)
        assertEquals("\"e1\"", captured!!.headers[HttpHeaders.IfMatch])
        assertEquals("e2", etag)
    }

    @Test
    fun getReturnsNullOn404() = runTest {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.NotFound) })
        val backend = WebDavBackend(client, base)
        assertNull(backend.get("state/missing.json"))
    }

    @Test
    fun unauthorizedIsClassified() = runTest {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.Unauthorized) })
        val backend = WebDavBackend(client, base)
        val failure = assertFailsWith<SyncFailure> { backend.get("state/abc.json") }
        assertEquals("unauthorized", failure.code)
    }

    @Test
    fun mkdirToleratesAlreadyExisting() = runTest {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.MethodNotAllowed) })
        val backend = WebDavBackend(client, base)
        backend.mkdir("books")
    }

    @Test
    fun putConflictIsVisibleToTheCaller() = runTest {
        val client = HttpClient(MockEngine { respond("", HttpStatusCode.PreconditionFailed) })
        val backend = WebDavBackend(client, base)
        assertNull(backend.put("state/abc.json", byteArrayOf(1), ifMatch = "\"gone\""))
    }
}
