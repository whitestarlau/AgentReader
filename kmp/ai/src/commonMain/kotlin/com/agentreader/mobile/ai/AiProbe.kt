package com.agentreader.mobile.ai

import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.TimeSource

/** What 设置 → AI 对话 → 测试连接 shows: one line, plus whether it went through. */
data class AiProbeResult(val ok: Boolean, val message: String)

/**
 * Checks an endpoint with **one real, minimal request** — one token, "ping".
 *
 * A `/models` call would prove the address and the key but not the model, and a model name typo is
 * exactly the mistake this button is meant to catch. One token costs a rounding error.
 */
suspend fun probeAiConnection(
    config: AiConfig,
    timeoutMillis: Long = 15_000,
    /** OpenCode gateways need `x-opencode-session`; the probe sends one so it tests the real path. */
    sessionId: String = "agentreader-probe",
): AiProbeResult {
    if (config.baseUrl.isBlank()) return AiProbeResult(false, "先填接口地址")
    if (config.model.isBlank()) return AiProbeResult(false, "先填模型名")
    val apiKey = runCatching { requireApiKey(config.apiKey) }.getOrElse { failure ->
        return AiProbeResult(false, failure.message ?: "API Key 有问题")
    }

    val anthropic = config.api.equals("anthropic", ignoreCase = true)
    val url = config.baseUrl.trimEnd('/') + if (anthropic) "/messages" else "/chat/completions"
    val body = buildJsonObject {
        put("model", config.model.trim())
        put("max_tokens", 1)
        put("stream", false)
        put(
            "messages",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("role", "user")
                        put("content", "ping")
                    },
                )
            },
        )
    }.toString()

    val started = TimeSource.Monotonic.markNow()
    val client = createChatHttpClient()
    return try {
        val response = withTimeoutOrNull(timeoutMillis) {
            client.request(url) {
                method = HttpMethod.Post
                contentType(ContentType.Application.Json)
                if (anthropic) {
                    header("x-api-key", apiKey)
                    header("anthropic-version", "2023-06-01")
                } else {
                    header(HttpHeaders.Authorization, "Bearer $apiKey")
                    if (sessionId.isNotBlank()) header(SESSION_HEADER, sessionId)
                }
                setBody(body)
            }
        }
        val elapsed = started.elapsedNow().inWholeMilliseconds
        when {
            response == null -> AiProbeResult(false, "超时：${timeoutMillis / 1000}s 内没有回应（地址或网络不通？）")
            response.status.value in 200..299 ->
                AiProbeResult(true, "连接成功 · ${config.model} · ${elapsed}ms")
            else -> {
                val text = runCatching { response.bodyAsText() }.getOrDefault("")
                AiProbeResult(false, "HTTP ${response.status.value}：${errorMessage(text)}")
            }
        }
    } catch (failure: Throwable) {
        AiProbeResult(false, "连不上：${failure.message ?: failure::class.simpleName}")
    } finally {
        runCatching { client.close() }
    }
}

/** Providers all answer errors as `{"error":{"message":…}}`; fall back to the raw body. */
private fun errorMessage(body: String): String {
    val parsed = runCatching {
        Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()
    return parsed?.takeIf { it.isNotBlank() } ?: body.take(180).ifBlank { "没有返回内容" }
}
