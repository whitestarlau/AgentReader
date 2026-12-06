package com.agentreader.mobile.ai

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatEngineTest {

    private class ScriptedProvider(private val turns: List<List<ProviderEvent>>) : ChatProvider {
        var calls = 0
        var lastSessionId: String? = null
        override suspend fun stream(
            model: String,
            messages: List<ChatMessage>,
            tools: List<ToolDefinition>,
            sessionId: String?,
        ): Flow<ProviderEvent> = flow {
            lastSessionId = sessionId
            val events = turns[calls++]
            for (event in events) emit(event)
        }
    }

    private class PageTool : ToolBox {
        override val definitions = listOf(
            ToolDefinition("read_page", "read", buildJsonObject {}),
        )
        override suspend fun execute(name: String, argumentsJson: String): String = "PAGE TEXT"
    }

    @Test
    fun runsTheToolLoopAndKeepsHistoryConsistent() = runTest {
        val provider = ScriptedProvider(
            listOf(
                listOf(
                    ProviderEvent.Text("Let me look. "),
                    ProviderEvent.ToolCallDelta(0, id = "call_1", name = "read_page", argumentsDelta = "{\"page\":1}"),
                    ProviderEvent.Done("tool_calls"),
                ),
                listOf(
                    ProviderEvent.Text("It says PAGE TEXT."),
                    ProviderEvent.Done("stop"),
                ),
            ),
        )
        val engine = ChatEngine(provider, AiConfig("https://x", "k", "m"), PageTool())
        val history = mutableListOf<ChatMessage>(ChatMessage("user", "what does page 1 say?"))
        val events = engine.run(history).toList()

        assertTrue(events.any { it is ChatEvent.ToolStarted })
        assertTrue(events.any { it is ChatEvent.ToolFinished && it.output == "PAGE TEXT" })
        assertEquals("stop", (events.last() as ChatEvent.Done).stopReason)

        assertEquals(2, provider.calls)
        assertEquals(4, history.size)
        assertEquals("assistant", history[1].role)
        assertEquals("read_page", history[1].toolCalls.single().name)
        assertEquals("tool", history[2].role)
        assertEquals("call_1", history[2].toolCallId)
        assertEquals("It says PAGE TEXT.", history[3].content)
    }

    @Test
    fun theConversationIdIsForwardedAsTheSessionId() = runTest {
        val provider = ScriptedProvider(listOf(listOf(ProviderEvent.Done("stop"))))
        ChatEngine(provider, AiConfig("https://x", "k", "m"), sessionId = "conv-42")
            .run(mutableListOf())
            .toList()
        assertEquals("conv-42", provider.lastSessionId)
    }

    @Test
    fun providerFailureBecomesAnErrorEvent() = runTest {
        val provider = object : ChatProvider {
            override suspend fun stream(
                model: String,
                messages: List<ChatMessage>,
                tools: List<ToolDefinition>,
                sessionId: String?,
            ): Flow<ProviderEvent> = flow { throw AiException("boom") }
        }
        val events = ChatEngine(provider, AiConfig("https://x", "k", "m")).run(mutableListOf()).toList()
        assertEquals("boom", (events.single() as ChatEvent.Error).message)
    }
}
