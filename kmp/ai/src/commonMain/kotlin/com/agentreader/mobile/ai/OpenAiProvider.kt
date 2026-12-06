package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What the OpenCode gateways use to route a conversation to one upstream. */
internal const val SESSION_HEADER = "x-opencode-session"

private val json = Json { ignoreUnknownKeys = true }

internal fun JsonObject.str(field: String): String? =
    (this[field] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.int(field: String): Int? =
    (this[field] as? JsonPrimitive)?.intOrNull

/**
 * OpenAI-compatible `/chat/completions`, streamed as SSE. Covers every endpoint the desktop app
 * talks to (OpenAI, DeepSeek, local llama.cpp, …): `delta.content`, `reasoning_content`,
 * `tool_calls` fragments and the final `usage` chunk.
 */
class OpenAiProvider(
    private val client: HttpClient,
    private val config: AiConfig,
) : ChatProvider {

    override suspend fun stream(
        model: String,
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        sessionId: String?,
    ): Flow<ProviderEvent> = flow {
        // Before anything else: a key with a newline cannot even be put in a header.
        val apiKey = requireApiKey(config.apiKey)
        val body = requestBody(model, messages, tools)
        val response = client.request(config.baseUrl.trimEnd('/') + "/chat/completions") {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            header(HttpHeaders.Authorization, "Bearer $apiKey")
            // OpenCode's gateways route on this header and reject requests without it; harmless
            // everywhere else, and the desktop app has always sent it.
            sessionId?.takeIf { it.isNotBlank() }?.let { header(SESSION_HEADER, it) }
            setBody(body.toString())
        }
        if (response.status.value !in 200..299) {
            val detail = runCatching {
                response.bodyAsChannel().readBuffer().readByteArray().decodeToString()
            }.getOrDefault("")
            throw AiException("HTTP ${response.status.value}: ${detail.take(300)}")
        }

        val channel = response.bodyAsChannel()
        var stop: String? = null
        while (true) {
            val line = channel.readUTF8Line() ?: break
            if (!line.startsWith("data:")) continue
            val payload = line.removePrefix("data:").trim()
            if (payload.isEmpty()) continue
            if (payload == "[DONE]") {
                emit(ProviderEvent.Done(stop))
                break
            }
            val chunk = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
            chunk["usage"]?.jsonObjectOrNull()?.let { usage ->
                emit(
                    ProviderEvent.Usage(
                        inputTokens = usage.int("prompt_tokens") ?: 0,
                        outputTokens = usage.int("completion_tokens") ?: 0,
                    ),
                )
            }
            val choice = chunk["choices"]?.jsonArrayOrNull()?.firstOrNull()?.jsonObjectOrNull() ?: continue
            choice["finish_reason"]?.let { stop = (it as? JsonPrimitive)?.contentOrNull }
            val delta = choice["delta"]?.jsonObjectOrNull() ?: continue
            (delta["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                emit(ProviderEvent.Text(it))
            }
            (delta["reasoning_content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                emit(ProviderEvent.Reasoning(it))
            }
            delta["tool_calls"]?.jsonArrayOrNull()?.forEach { element ->
                val call = element.jsonObjectOrNull() ?: return@forEach
                val function = call["function"]?.jsonObjectOrNull()
                emit(
                    ProviderEvent.ToolCallDelta(
                        index = call.int("index") ?: 0,
                        id = call.str("id"),
                        name = function?.str("name"),
                        argumentsDelta = function?.str("arguments"),
                    ),
                )
            }
        }
    }

    private fun requestBody(
        model: String,
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
    ): JsonObject = buildJsonObject {
        put("model", model)
        put("stream", true)
        put("stream_options", buildJsonObject { put("include_usage", true) })
        put("messages", JsonArray(messages.map { it.toWire() }))
        if (tools.isNotEmpty()) {
            put(
                "tools",
                JsonArray(
                    tools.map { tool ->
                        buildJsonObject {
                            put("type", "function")
                            put(
                                "function",
                                buildJsonObject {
                                    put("name", tool.name)
                                    put("description", tool.description)
                                    put("parameters", tool.parameters)
                                },
                            )
                        }
                    },
                ),
            )
        }
    }

    private fun ChatMessage.toWire(): JsonObject = buildJsonObject {
        put("role", role)
        when (role) {
            "assistant" -> {
                put("content", if (content.isEmpty() && toolCalls.isNotEmpty()) JsonNull else JsonPrimitive(content))
                if (toolCalls.isNotEmpty()) {
                    put(
                        "tool_calls",
                        JsonArray(
                            toolCalls.map { call ->
                                buildJsonObject {
                                    put("id", call.id)
                                    put("type", "function")
                                    put(
                                        "function",
                                        buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", call.arguments)
                                        },
                                    )
                                }
                            },
                        ),
                    )
                }
            }
            "tool" -> {
                put("content", content)
                toolCallId?.let { put("tool_call_id", it) }
                name?.let { put("name", it) }
            }
            else -> put("content", content)
        }
    }
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject

private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray
