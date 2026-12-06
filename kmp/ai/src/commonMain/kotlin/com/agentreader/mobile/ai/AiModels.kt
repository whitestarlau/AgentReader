package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The provider's own model list.
 *
 * The OpenCode gateways publish `/models` without auth, which is the only way to keep up with 30–80
 * chat models that change weekly — a hard-coded list is wrong within a release. OpenAI, Anthropic and
 * DeepSeek need the key for the same call, and a local llama.cpp needs none; either way the request
 * carries whatever credentials we have.
 *
 * Non-chat entries are dropped: OpenCode answers with embeddings, image/video/transcription models
 * too (`type`), and filling a chat model picker with `text-embedding-3-small` only gets in the way.
 */
suspend fun fetchModelIds(config: AiConfig, timeoutMillis: Long = 15_000): List<String> {
    val client = createChatHttpClient()
    return try {
        withTimeoutOrNull(timeoutMillis) { fetchModelIdsWith(client, config) }
            ?: throw AiException("读取模型列表超时（${timeoutMillis / 1000}s）")
    } finally {
        runCatching { client.close() }
    }
}

/** The request part, taking the client so tests can hand it a mock engine. */
internal suspend fun fetchModelIdsWith(
    client: HttpClient,
    config: AiConfig,
    timeoutMillis: Long = 15_000,
): List<String> {
    val base = config.baseUrl.trim().trimEnd('/')
    if (base.isEmpty()) throw AiException("先填接口地址")
    val anthropic = config.api.equals("anthropic", ignoreCase = true)
    val apiKey = sanitizeApiKey(config.apiKey)

    val response = client.request("$base/models") {
        method = HttpMethod.Get
        if (anthropic) {
            if (apiKey.isNotEmpty()) header("x-api-key", apiKey)
            header("anthropic-version", "2023-06-01")
        } else if (apiKey.isNotEmpty()) {
            header(HttpHeaders.Authorization, "Bearer $apiKey")
        }
    }

    val body = runCatching { response.bodyAsText() }.getOrDefault("")
    if (response.status.value !in 200..299) {
        throw AiException("HTTP ${response.status.value}：${providerErrorMessage(body)}")
    }
    return parseModelIds(body)
}

/** Ids out of an OpenAI/Anthropic-shaped `{"data":[{"id":…}]}` body, chat entries only. */
internal fun parseModelIds(body: String): List<String> {
    val data = runCatching {
        Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
    }.getOrNull() ?: throw AiException("这个接口没有返回模型列表")

    val ids = data.mapNotNull { element ->
        val row = element.jsonObject
        val id = row["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        // `type` is OpenCode's addition; a plain OpenAI-compatible server sends no type at all.
        val type = row["type"]?.jsonPrimitive?.contentOrNull?.lowercase()
        if (type != null && type != "chat") return@mapNotNull null
        id
    }
    return ids.distinct()
}

/** `{"error":{"message":…}}` when the provider is polite, the raw body otherwise. */
private fun providerErrorMessage(body: String): String {
    val parsed = runCatching {
        Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
    }.getOrNull()
    return parsed?.takeIf { it.isNotBlank() } ?: body.take(180).ifBlank { "没有返回内容" }
}
