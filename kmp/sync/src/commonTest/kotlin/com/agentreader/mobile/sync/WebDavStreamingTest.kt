package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The streaming pair is what keeps a 400 MB book out of memory: it must go over the wire chunk by
 * chunk, with the length declared so servers that need `Content-Length` (many WebDAV providers do
 * for PUT) accept it, and the download must land in an okio sink.
 */
class WebDavStreamingTest {

    private val base = "https://dav.test/dav"

    private fun backend(engine: MockEngine) = WebDavBackend(
        client = HttpClient(engine),
        endpoint = base,
        rootName = "AgentReader",
    )

    @Test
    fun putFromSendsAStreamedBodyWithItsLength() = runTest {
        val payload = ByteArray(200_000) { index -> (index % 97).toByte() }
        var captured: OutgoingContent? = null
        var capturedLength: Long? = null

        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Put, request.method)
            val body = request.body
            captured = body
            capturedLength = (body as? OutgoingContent)?.contentLength
            respond("", HttpStatusCode.Created, headersOf(HttpHeaders.ETag, "\"v2\""))
        }

        val etag = backend(engine).putFrom("books/x.pdf", payload.source(), length = payload.size.toLong())

        assertTrue(captured is OutgoingContent.WriteChannelContent, captured.toString())
        assertEquals(payload.size.toLong(), capturedLength, "length must be declared, not chunked blindly")
        assertEquals("v2", etag)
        assertEquals(payload.toList(), (captured as OutgoingContent).toByteArray().toList())
    }

    @Test
    fun getToWritesEveryByteIntoTheSink() = runTest {
        val payload = ByteArray(300_000) { index -> (index % 61).toByte() }
        val engine = MockEngine { respond(payload, HttpStatusCode.OK) }

        val sink = Buffer()
        val found = backend(engine).getTo("books/x.pdf", sink)

        assertTrue(found)
        assertEquals(payload.toList(), sink.readByteArray().toList())
    }

    @Test
    fun getToReportsAMissingFile() = runTest {
        val engine = MockEngine { respond("gone", HttpStatusCode.NotFound) }
        val sink = Buffer()

        val found = backend(engine).getTo("books/missing.pdf", sink)

        assertTrue(!found, "404 is a normal answer here, not an exception")
        assertEquals(0L, sink.size)
    }

    @Test
    fun streamingUploadCanBeRetried() = runTest {
        // A retried PUT must replay the source: the transfer reads from a fresh stream each time.
        var attempts = 0
        val payload = "streamed twice".encodeToByteArray()
        val engine = MockEngine {
            if (++attempts == 1) {
                respond("boom", HttpStatusCode.ServiceUnavailable)
            } else {
                respond("", HttpStatusCode.Created, headersOf(HttpHeaders.ETag, "\"ok\""))
            }
        }

        val backend = WebDavBackend(
            client = HttpClient(engine),
            endpoint = base,
            rootName = "AgentReader",
            sleep = { },
        )
        val result = backend.putFrom("books/y.pdf", payload.source(), length = payload.size.toLong())

        assertEquals(2, attempts)
        assertEquals("ok", result)
    }
}

private fun ByteArray.source(): okio.BufferedSource = Buffer().apply { write(this@source) }.buffer()
