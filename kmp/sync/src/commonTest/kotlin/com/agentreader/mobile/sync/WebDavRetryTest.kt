package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Real WebDAV providers rate-limit and blip; a sync that gives up on the first 429 is useless,
 * and one that retries forever hangs the app. These tests pin both ends.
 */
class WebDavRetryTest {

    private val base = "https://dav.test/dav"
    private val ok = """<?xml version="1.0" encoding="utf-8"?>
        <D:multistatus xmlns:D="DAV:">
          <D:response><D:href>/dav/AgentReader/state/abc.json</D:href>
            <D:propstat><D:prop><D:getcontentlength>1</D:getcontentlength><D:resourcetype/></D:prop></D:propstat>
          </D:response>
        </D:multistatus>""".trimIndent()

    private class Recorder {
        val waits = mutableListOf<Long>()
        suspend fun sleep(ms: Long) {
            waits += ms
        }
    }

    private fun backend(
        recorder: Recorder,
        policy: RetryPolicy = RetryPolicy(),
        handler: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): WebDavBackend {
        val engine = MockEngine { request -> handler(request) }
        return WebDavBackend(
            client = HttpClient(engine),
            endpoint = base,
            rootName = "AgentReader",
            sleep = recorder::sleep,
            retry = policy,
        )
    }

    @Test
    fun serverErrorIsRetriedThenSucceeds() = runTest {
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder) {
            if (++calls < 3) {
                respond("boom", HttpStatusCode.ServiceUnavailable)
            } else {
                respond(ok, HttpStatusCode.MultiStatus)
            }
        }

        val entries = backend.list("state")

        assertEquals(3, calls)
        assertEquals(listOf(400L, 800L), recorder.waits, "exponential backoff between attempts")
        assertEquals(1, entries.size)
    }

    @Test
    fun rateLimitHonoursRetryAfter() = runTest {
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder) {
            if (++calls == 1) {
                respond(
                    "slow down",
                    HttpStatusCode.TooManyRequests,
                    headersOf(HttpHeaders.RetryAfter, "2"),
                )
            } else {
                respond(ok, HttpStatusCode.MultiStatus)
            }
        }

        backend.list("state")

        assertEquals(2, calls)
        assertEquals(listOf(2_000L), recorder.waits, "Retry-After wins over our own backoff")
    }

    @Test
    fun unauthorisedIsNotRetried() = runTest {
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder) {
            calls++
            respond("nope", HttpStatusCode.Unauthorized)
        }

        val failure = assertFailsWith<SyncFailure> { backend.list("state") }

        assertEquals("unauthorized", failure.code)
        assertTrue(!failure.retryable)
        assertEquals(1, calls, "a wrong password must not be hammered")
        assertTrue(recorder.waits.isEmpty())
    }

    @Test
    fun persistentServerErrorGivesUpAfterMaxAttempts() = runTest {
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder, RetryPolicy(maxAttempts = 4)) {
            calls++
            respond("boom", HttpStatusCode.BadGateway)
        }

        val failure = assertFailsWith<SyncFailure> { backend.list("state") }

        assertEquals(4, calls)
        assertEquals(3, recorder.waits.size, "attempts - 1 waits")
        assertTrue(recorder.waits.all { it <= 8_000L }, "backoff is capped")
        assertEquals(502, failure.status)
    }

    @Test
    fun forbiddenIsNotRetried() = runTest {
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder) {
            calls++
            respond("forbidden", HttpStatusCode.Forbidden)
        }

        val failure = assertFailsWith<SyncFailure> { backend.get("state/x.json") }

        assertEquals("forbidden", failure.code)
        assertEquals(1, calls, "permanent failures must not be retried")
        assertTrue(recorder.waits.isEmpty())
    }

    @Test
    fun conditionalWriteConflictSurfacesToTheCaller() = runTest {
        // 412 is the sync engine's "remote changed" signal, not an error to retry.
        val recorder = Recorder()
        var calls = 0
        val backend = backend(recorder) {
            calls++
            respond("stale", HttpStatusCode.PreconditionFailed)
        }

        backend.put("state/x.json", byteArrayOf(1), ifMatch = "old")

        assertEquals(1, calls)
        assertTrue(recorder.waits.isEmpty())
    }

    @Test
    fun backoffIsCappedByThePolicy() {
        val policy = RetryPolicy(baseDelayMs = 3_000, maxDelayMs = 5_000)
        assertEquals(3_000, policy.delayFor(1))
        assertEquals(5_000, policy.delayFor(2))
        assertEquals(5_000, policy.delayFor(5))
    }
}
