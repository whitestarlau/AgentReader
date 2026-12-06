package com.agentreader.mobile.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** A tool invocation the model asked for. */
@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String = "{}",
)

/** One message in the wire conversation; mirrors the desktop app's rows. */
@Serializable
data class ChatMessage(
    val role: String,
    val content: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null,
)

@Serializable
data class ToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

data class AiConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    /** `openai` or `anthropic`. */
    val api: String = "openai",
)

/** Raw events one provider emits while streaming one assistant message. */
sealed interface ProviderEvent {
    data class Text(val delta: String) : ProviderEvent
    data class Reasoning(val delta: String) : ProviderEvent
    data class ToolCallDelta(
        val index: Int,
        val id: String? = null,
        val name: String? = null,
        val argumentsDelta: String? = null,
    ) : ProviderEvent
    data class Usage(val inputTokens: Int, val outputTokens: Int) : ProviderEvent
    data class Done(val stopReason: String?) : ProviderEvent
}

interface ChatProvider {
    suspend fun stream(
        model: String,
        messages: List<ChatMessage>,
        tools: List<ToolDefinition>,
        /**
         * Stable id for this conversation, sent as `x-opencode-session`.
         *
         * The OpenCode gateways answer 400 without it ("cannot be routed efficiently … missing
         * x-opencode-session"), and the Electron build has always passed the conversation id here.
         */
        sessionId: String? = null,
    ): Flow<ProviderEvent>
}

/** What the UI listens to during one turn. */
sealed interface ChatEvent {
    data class Text(val delta: String) : ChatEvent
    data class Reasoning(val delta: String) : ChatEvent
    data class ToolStarted(val call: ToolCall) : ChatEvent
    data class ToolFinished(val call: ToolCall, val output: String) : ChatEvent
    data class Usage(val inputTokens: Int, val outputTokens: Int) : ChatEvent
    data class Done(val stopReason: String?) : ChatEvent
    data class Error(val message: String) : ChatEvent
}

class AiException(message: String, val retryable: Boolean = false) : Exception(message)

/** A set of tools the chat loop may call (document tools now, web search later). */
interface ToolBox {
    val definitions: List<ToolDefinition>
    suspend fun execute(name: String, argumentsJson: String): String
}
