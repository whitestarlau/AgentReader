package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

private val anthropicJson = Json { ignoreUnknownKeys = true }

/**
 * Anthropic `/messages` with SSE. The system prompt is lifted to the top level, tool results go
 * inside a user message, and tool inputs arrive as partial JSON (`input_json_delta`).
 */
class AnthropicProvider(
    private val client: HttpClient,
    private val config: AiConfig,
) : ChatProvider {

    override suspend fun stream(
        model: String,
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        // Anthropic's own API has no notion of this; the desktop app does not send it here either.
        sessionId: String?,
    ): Flow<ProviderEvent> = flow {
        val system = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 4096)
            put("stream", true)
            if (system.isNotEmpty()) put("system", system)
            put("messages", JsonArray(toAnthropicMessages(messages)))
            if (tools.isNotEmpty()) {
                put(
                    "tools",
                    JsonArray(
                        tools.map { tool ->
                            buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("input_schema", tool.parameters)
                            }
                        },
                    ),
                )
            }
        }

        val apiKey = requireApiKey(config.apiKey)
        val response = client.request(config.baseUrl.trimEnd('/') + "/messages") {
            method = HttpMethod.Post
            contentType(ContentType.Application.Json)
            header("x-api-key", apiKey)
            header("anthropic-version", "2023-06-01")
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
            val event = runCatching { anthropicJson.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
            when (event.str("type")) {
                "message_start" -> {
                    val usage = event["message"]?.let { (it as? JsonObject)?.get("usage") as? JsonObject }
                    emit(ProviderEvent.Usage(usage?.int("input_tokens") ?: 0, 0))
                }
                "content_block_start" -> {
                    val block = event["content_block"] as? JsonObject ?: continue
                    if (block.str("type") == "tool_use") {
                        emit(
                            ProviderEvent.ToolCallDelta(
                                index = event.int("index") ?: 0,
                                id = block.str("id"),
                                name = block.str("name"),
                                argumentsDelta = null,
                            ),
                        )
                    }
                }
                "content_block_delta" -> {
                    val delta = event["delta"] as? JsonObject ?: continue
                    when (delta.str("type")) {
                        "text_delta" -> delta.str("text")?.takeIf { it.isNotEmpty() }?.let { emit(ProviderEvent.Text(it)) }
                        "thinking_delta" -> delta.str("thinking")?.takeIf { it.isNotEmpty() }?.let { emit(ProviderEvent.Reasoning(it)) }
                        "input_json_delta" -> emit(
                            ProviderEvent.ToolCallDelta(
                                index = event.int("index") ?: 0,
                                argumentsDelta = delta.str("partial_json"),
                            ),
                        )
                    }
                }
                "message_delta" -> {
                    val delta = event["delta"] as? JsonObject
                    delta?.str("stop_reason")?.let { stop = it }
                    val usage = event["usage"] as? JsonObject
                    usage?.int("output_tokens")?.let { emit(ProviderEvent.Usage(0, it)) }
                }
                "message_stop" -> {
                    emit(ProviderEvent.Done(stop))
                    return@flow
                }
                "error" -> {
                    val error = event["error"] as? JsonObject
                    throw AiException(error?.str("message") ?: "Anthropic stream error")
                }
            }
        }
        emit(ProviderEvent.Done(stop))
    }

    private fun toAnthropicMessages(messages: List<ChatMessage>): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        for (message in messages) {
            when (message.role) {
                "system" -> Unit
                "tool" -> out += buildJsonObject {
                    put("role", "user")
                    put(
                        "content",
                        JsonArray(
                            listOf(
                                buildJsonObject {
                                    put("type", "tool_result")
                                    put("tool_use_id", message.toolCallId ?: "")
                                    put("content", message.content)
                                },
                            ),
                        ),
                    )
                }
                "assistant" -> out += buildJsonObject {
                    put("role", "assistant")
                    val blocks = ArrayList<JsonObject>()
                    if (message.content.isNotEmpty()) {
                        blocks += buildJsonObject {
                            put("type", "text")
                            put("text", message.content)
                        }
                    }
                    for (call in message.toolCalls) {
                        val input = runCatching { anthropicJson.parseToJsonElement(call.arguments) as? JsonObject }
                            .getOrNull() ?: JsonObject(emptyMap())
                        blocks += buildJsonObject {
                            put("type", "tool_use")
                            put("id", call.id)
                            put("name", call.name)
                            put("input", input)
                        }
                    }
                    put("content", JsonArray(blocks))
                }
                else -> out += buildJsonObject {
                    put("role", "user")
                    put("content", message.content)
                }
            }
        }
        return out
    }
}
