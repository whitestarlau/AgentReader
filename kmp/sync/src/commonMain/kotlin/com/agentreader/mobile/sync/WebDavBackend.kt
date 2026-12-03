package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.encodeURLPath
import kotlinx.coroutines.delay
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** The platform HTTP client for sync (OkHttp on Android/JVM, Darwin on iOS). */
internal expect fun createSyncHttpClient(): HttpClient

/** A WebDAV backend on the platform's HTTP client; the only factory the app layer needs. */
fun createWebDavBackend(endpoint: String, root: String, username: String, password: String): WebDavBackend =
    WebDavBackend(createSyncHttpClient(), endpoint, root, username, password)

/** One entry of a remote directory, already relative to the sync root. */
data class RemoteEntry(
    val path: String,
    val isDirectory: Boolean,
    val size: Long?,
    val etag: String?,
    val lastModified: String?,
)

/**
 * How many times a retryable failure (network blip, 5xx, 429) is retried, and how long to wait.
 * Real WebDAV providers rate-limit aggressively (坚果云 answers 429 when a sync lists a large
 * tree), so a single attempt is not enough; a runaway loop is worse, hence the cap.
 */
data class RetryPolicy(
    val maxAttempts: Int = 4,
    val baseDelayMs: Long = 400,
    val maxDelayMs: Long = 8_000,
) {
    /** Exponential backoff: 400, 800, 1600 ms … capped at [maxDelayMs]. */
    fun delayFor(attempt: Int): Long {
        var delay = baseDelayMs
        repeat((attempt - 1).coerceAtLeast(0)) {
            delay = if (delay >= maxDelayMs) maxDelayMs else delay * 2
        }
        return delay.coerceAtMost(maxDelayMs)
    }
}

/** A classified backend failure, the same codes the desktop app's sync engine switches on. */
class SyncFailure(
    val code: String,
    message: String,
    val status: Int? = null,
    val retryable: Boolean = false,
    /** From `Retry-After`, when the server told us how long to wait. */
    val retryAfterMs: Long? = null,
) : Exception(message)

/**
 * The storage contract the sync engine talks to. Paths are relative to the sync root
 * (`AgentReader/`), never absolute and never with a leading slash.
 */
interface SyncBackend {
    suspend fun list(path: String): List<RemoteEntry>
    suspend fun get(path: String): ByteArray?
    suspend fun put(path: String, bytes: ByteArray, ifMatch: String? = null, ifNoneMatchAny: Boolean = false): String?
    suspend fun delete(path: String)
    suspend fun mkdir(path: String)
    suspend fun move(from: String, to: String)
}

/**
 * WebDAV over Ktor. Preemptive Basic auth (many servers answer 401 before a challenge anyway),
 * `Depth: 1` listings, conditional writes, and the same status classification as the desktop app.
 */
class WebDavBackend(
    private val client: HttpClient,
    endpoint: String,
    private val rootName: String = "AgentReader",
    username: String = "",
    @Suppress("UNUSED_PARAMETER") password: String = "",
    private val retry: RetryPolicy = RetryPolicy(),
    /** Injected so tests can assert the backoff without sleeping. */
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) : SyncBackend {

    private val base: String = endpoint.trimEnd('/') + "/" + rootName.trim('/') + "/"

    private val basePath: String = run {
        val decoded = WebDavXml.percentDecode(Url(base).encodedPath)
        if (decoded.endsWith("/")) decoded else "$decoded/"
    }

    private val authorization: String? = if (username.isNotEmpty()) {
        @OptIn(ExperimentalEncodingApi::class)
        "Basic " + Base64.encode("$username:$password".encodeToByteArray())
    } else {
        null
    }

    override suspend fun list(path: String): List<RemoteEntry> {
        val requestPath = path.trim('/')
        val body = """<?xml version="1.0" encoding="utf-8"?>
            |<D:propfind xmlns:D="DAV:"><D:prop>
            |<D:getcontentlength/><D:getlastmodified/><D:getetag/><D:resourcetype/>
            |</D:prop></D:propfind>""".trimMargin()
        val response = execute("PROPFIND", requestPath, body = body.encodeToByteArray()) {
            header("Depth", "1")
            header(HttpHeaders.ContentType, "application/xml; charset=utf-8")
        } ?: throw SyncFailure("server", "PROPFIND 没有返回内容")
        val xml = response.readBytes().decodeToString()
        return WebDavXml.parse(xml).mapNotNull { entry ->
            val relative = relativePath(entry.href) ?: return@mapNotNull null
            if (relative == requestPath) return@mapNotNull null
            RemoteEntry(relative, entry.isDirectory, entry.size, entry.etag, entry.lastModified)
        }
    }

    override suspend fun get(path: String): ByteArray? {
        val response = execute("GET", path, acceptMissing = true) ?: return null
        return response.readBytes()
    }

    override suspend fun put(
        path: String,
        bytes: ByteArray,
        ifMatch: String?,
        ifNoneMatchAny: Boolean,
    ): String? {
        val response = execute("PUT", path, body = bytes, acceptConflict = true) {
            contentType(ContentType.Application.OctetStream)
            ifMatch?.let { header(HttpHeaders.IfMatch, it) }
            if (ifNoneMatchAny) header(HttpHeaders.IfNoneMatch, "*")
        }
        return response?.headers?.get(HttpHeaders.ETag)?.trim('"')
    }

    override suspend fun delete(path: String) {
        execute("DELETE", path, acceptMissing = true)
    }

    override suspend fun mkdir(path: String) {
        execute("MKCOL", path, acceptExisting = true)
    }

    override suspend fun move(from: String, to: String) {
        execute("MOVE", from) {
            header("Destination", base + to.trim('/').encodeURLPath())
            header("Overwrite", "T")
        }
    }

    private suspend fun execute(
        method: String,
        path: String,
        body: ByteArray? = null,
        acceptMissing: Boolean = false,
        acceptConflict: Boolean = false,
        acceptExisting: Boolean = false,
        configure: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {},
    ): HttpResponse? {
        var attempt = 1
        while (true) {
            try {
                return executeOnce(method, path, body, acceptMissing, acceptConflict, acceptExisting, configure)
            } catch (failure: SyncFailure) {
                if (!failure.retryable || attempt >= retry.maxAttempts) throw failure
                sleep(failure.retryAfterMs ?: retry.delayFor(attempt))
                attempt++
            }
        }
    }

    private suspend fun executeOnce(
        method: String,
        path: String,
        body: ByteArray?,
        acceptMissing: Boolean,
        acceptConflict: Boolean,
        acceptExisting: Boolean,
        configure: io.ktor.client.request.HttpRequestBuilder.() -> Unit,
    ): HttpResponse? {
        val url = base + path.trim('/').encodeURLPath()
        val response = try {
            client.request(url) {
                this.method = HttpMethod(method)
                authorization?.let { header(HttpHeaders.Authorization, it) }
                if (body != null) setBody(body)
                configure()
            }
        } catch (t: Throwable) {
            if (t is SyncFailure) throw t
            val message = t.message ?: "network error"
            val tls = message.contains("TLS", ignoreCase = true) || message.contains("certificate", ignoreCase = true)
            throw SyncFailure(if (tls) "tls" else "network", message, retryable = !tls)
        }

        val status = response.status.value
        if (status in 200..299 || status == 207) return response
        if (acceptMissing && status == 404) return null
        if (acceptExisting && (status == 405 || status == 409)) return response
        if (acceptConflict && status == 412) return response
        throw failureFor(status, response)
    }

    private fun relativePath(href: String): String? {
        val pathOnly = if (href.startsWith("http://") || href.startsWith("https://")) {
            WebDavXml.percentDecode(Url(href).encodedPath)
        } else {
            href.substringBefore('?').substringBefore('#')
        }
        if (!pathOnly.startsWith(basePath)) return null
        return pathOnly.removePrefix(basePath).trimEnd('/').ifEmpty { null }
    }

    private fun failureFor(status: Int, response: HttpResponse): SyncFailure {
        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()
        val retryAfterMs = when {
            retryAfter == null -> null
            retryAfter.all { it.isDigit() } -> retryAfter.toLongOrNull()?.times(1000)
            else -> null // HTTP-date form: fall back to our own backoff.
        }
        return failureFor(status).let { base ->
            if (base.retryable) SyncFailure(base.code, base.message ?: "", base.status, true, retryAfterMs) else base
        }
    }

    private fun failureFor(status: Int): SyncFailure = when (status) {
        401 -> SyncFailure("unauthorized", "需要登录或口令错误", status)
        403 -> SyncFailure("forbidden", "没有权限访问这个目录", status)
        404 -> SyncFailure("not-found", "远端路径不存在", status)
        405 -> SyncFailure("method-not-allowed", "服务端不支持这个方法", status)
        409, 412 -> SyncFailure("conflict", "远端内容已被修改", status)
        423 -> SyncFailure("locked", "目录被锁定", status)
        429 -> SyncFailure("rate-limited", "请求太频繁，稍后再试", status, retryable = true)
        507 -> SyncFailure("quota", "云盘配额不足", status)
        in 500..599 -> SyncFailure("server", "服务端错误 $status", status, retryable = true)
        else -> SyncFailure("server", "请求失败 $status", status)
    }
}

private suspend fun HttpResponse.readBytes(): ByteArray =
    bodyAsChannel().readBuffer().readByteArray()

@Suppress("unused")
private fun statusName(code: Int): String = HttpStatusCode.fromValue(code).description
