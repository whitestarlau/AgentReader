package com.agentreader.mobile.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject

private class PendingCall {
    var id: String = ""
    var name: String = ""
    val arguments = StringBuilder()

    fun toCall(index: Int): ToolCall = ToolCall(
        id = id.ifEmpty { "call_$index" },
        name = name,
        arguments = arguments.toString().ifEmpty { "{}" },
    )
}

/**
 * One chat turn, including the tool loop: stream the assistant message, run every requested
 * tool, feed the results back, and repeat until the model answers without tools (or the turn
 * budget runs out). The caller's history list is updated in place, so it can be persisted.
 */
class ChatEngine(
    private val provider: ChatProvider,
    private val config: AiConfig,
    private val tools: ToolBox? = null,
    private val maxTurns: Int = 8,
    /** Conversation id, forwarded as `x-opencode-session` so gateways can route the session. */
    private val sessionId: String? = null,
) {
    suspend fun run(history: MutableList<ChatMessage>): Flow<ChatEvent> = flow {
        var turn = 0
        while (true) {
            turn++
            // Insertion-ordered by tool-call index; sortedMapOf is JVM-only.
            val pending = mutableMapOf<Int, PendingCall>()
            val text = StringBuilder()
            var stop: String? = null
            try {
                provider.stream(config.model, history, tools?.definitions.orEmpty(), sessionId).collect { event ->
                    when (event) {
                        is ProviderEvent.Text -> {
                            text.append(event.delta)
                            emit(ChatEvent.Text(event.delta))
                        }
                        is ProviderEvent.Reasoning -> emit(ChatEvent.Reasoning(event.delta))
                        is ProviderEvent.ToolCallDelta -> {
                            val call = pending.getOrPut(event.index) { PendingCall() }
                            event.id?.let { call.id = it }
                            event.name?.let { call.name = it }
                            event.argumentsDelta?.let { call.arguments.append(it) }
                        }
                        is ProviderEvent.Usage -> emit(ChatEvent.Usage(event.inputTokens, event.outputTokens))
                        is ProviderEvent.Done -> stop = event.stopReason
                    }
                }
            } catch (t: Throwable) {
                emit(ChatEvent.Error(t.message ?: "请求失败"))
                return@flow
            }

            val toolCalls = pending.entries
                .sortedBy { it.key }
                .filter { it.value.name.isNotEmpty() }
                .map { it.value.toCall(it.key) }
            history += ChatMessage(role = "assistant", content = text.toString(), toolCalls = toolCalls)

            if (toolCalls.isEmpty() || tools == null || turn >= maxTurns) {
                emit(ChatEvent.Done(stop))
                return@flow
            }
            for (call in toolCalls) {
                emit(ChatEvent.ToolStarted(call))
                val output = try {
                    tools.execute(call.name, call.arguments)
                } catch (t: Throwable) {
                    "Error: ${t.message ?: t::class.simpleName}"
                }
                emit(ChatEvent.ToolFinished(call, output))
                history += ChatMessage(role = "tool", content = output, toolCallId = call.id, name = call.name)
            }
        }
    }
}

/** The system prompt: who the assistant is, what document it is looking at, what it may call. */
fun buildSystemPrompt(
    title: String,
    format: String,
    pageCount: Int,
    chapterCount: Int,
    currentText: String?,
    tools: List<ToolDefinition>,
    today: String = "",
): String = buildString {
    appendLine("你是 AgentReader 的阅读助手，帮助用户理解正在阅读的文档。")
    if (today.isNotBlank()) appendLine("今天是 $today。")
    appendLine()
    appendLine("文档：《$title》，格式 $format，共 $pageCount 页 / $chapterCount 章。")
    if (!currentText.isNullOrBlank()) {
        appendLine()
        appendLine("读者当前看到的内容（节选）：")
        appendLine(currentText.take(800))
    }
    if (tools.isNotEmpty()) {
        appendLine()
        appendLine("你可以调用这些工具获取更多内容：")
        for (tool in tools) appendLine("- ${tool.name}：${tool.description}")
    }
    appendLine()
    append("回答要具体、引用页码或章节；不确定时说明，不要编造原文。")
}

/** Convenience for tests and callers that only need one assistant message. */
fun ChatMessage.userText(): String = content
