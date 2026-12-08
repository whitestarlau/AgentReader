package com.agentreader.mobile.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The transcript on disk has two shapes: the desktop app's one-row-per-turn `timeline`, and the raw
 * tool loop the first mobile builds wrote (an assistant row per round plus `role = "tool"` rows).
 * Both have to fold into the same turn list, and that turn list has to rebuild a valid history.
 */
class ConversationTimelineTest {

    private val legacyRows = listOf(
        StoredMessage(id = "u1", timestamp = 1, role = "user", content = "这章讲了什么"),
        StoredMessage(
            id = "a1",
            timestamp = 2,
            role = "assistant",
            content = "",
            toolCalls = listOf(ToolCall("c1", "read_page", "{\"page\":1}")),
        ),
        StoredMessage(id = "t1", timestamp = 3, role = "tool", content = "PAGE ONE", toolCallId = "c1", name = "read_page"),
        StoredMessage(
            id = "a2",
            timestamp = 4,
            role = "assistant",
            content = "",
            toolCalls = listOf(ToolCall("c2", "read_page", "{\"page\":2}")),
        ),
        StoredMessage(id = "t2", timestamp = 5, role = "tool", content = "PAGE TWO", toolCallId = "c2", name = "read_page"),
        StoredMessage(id = "a3", timestamp = 6, role = "assistant", content = "答案"),
    )

    @Test
    fun foldsTheLegacyLoopIntoOneTurnWithResults() {
        val turns = foldTurns(legacyRows)

        assertEquals(listOf("u1", "a3"), turns.map { it.id })
        val turn = turns.last()
        assertEquals("答案", turn.content)
        assertEquals(
            listOf(
                TimelineItem.Tool("c1", "read_page", "{\"page\":1}", result = "PAGE ONE", pending = false),
                TimelineItem.Tool("c2", "read_page", "{\"page\":2}", result = "PAGE TWO", pending = false),
            ),
            turn.timeline,
        )
    }

    @Test
    fun historyRebuildsAssistantToolPairsNotAFlatAnswer() {
        val history = historyMessages(foldTurns(legacyRows))

        // Both calls belong to the same model round: one assistant message, two tool results.
        assertEquals(listOf("user", "assistant", "tool", "tool", "assistant"), history.map { it.role })
        assertEquals(listOf("c1", "c2"), history[1].toolCalls.map { it.id })
        assertEquals("PAGE ONE", history[2].content)
        assertEquals("c1", history[2].toolCallId)
        assertEquals("PAGE TWO", history[3].content)
        assertEquals("答案", history.last().content)
    }

    @Test
    fun thinkingAfterAToolStartsANewModelRound() {
        val rows = listOf(
            StoredMessage(id = "u1", timestamp = 1, role = "user", content = "问"),
            StoredMessage(
                id = "a1",
                timestamp = 2,
                role = "assistant",
                content = "答",
                timeline = listOf(
                    TimelineItem.Reasoning("先读第一页"),
                    TimelineItem.Tool("c1", "read_page", "{}", result = "P1", pending = false),
                    TimelineItem.Reasoning("再读第二页"),
                    TimelineItem.Tool("c2", "read_page", "{}", result = "P2", pending = false),
                ),
            ),
        )
        val history = historyMessages(foldTurns(rows))

        assertEquals(listOf("user", "assistant", "tool", "assistant", "tool", "assistant"), history.map { it.role })
        assertEquals("c1", history[1].toolCalls.single().id)
        assertEquals("c2", history[3].toolCalls.single().id)
    }

    @Test
    fun pendingCallsNeverBecomeHistory() {
        val rows = listOf(
            StoredMessage(id = "u1", timestamp = 1, role = "user", content = "问"),
            StoredMessage(
                id = "a1",
                timestamp = 2,
                role = "assistant",
                content = "答",
                timeline = listOf(TimelineItem.Tool("c1", "read_page", "{}", pending = true)),
            ),
        )

        assertEquals(listOf("user", "assistant"), historyMessages(foldTurns(rows)).map { it.role })
    }

    @Test
    fun longToolResultsAreClippedAndTheOldestRoundsDropped() {
        val long = "x".repeat(5000)
        // Each round is "think, then read": rounds are what the budget can drop as a unit.
        val rounds = (1..6).flatMap { index ->
            listOf(
                TimelineItem.Reasoning("round $index"),
                TimelineItem.Tool("c$index", "read_page", "{}", result = long, pending = false),
            )
        }
        val rows = listOf(
            StoredMessage(id = "u1", timestamp = 1, role = "user", content = "问"),
            StoredMessage(id = "a1", timestamp = 2, role = "assistant", content = "答", timeline = rounds),
        )
        val history = historyMessages(foldTurns(rows))

        val toolMessages = history.filter { it.role == "tool" }
        // Six rounds of ~4 000 chars blow the 20 000 budget, so the oldest rounds are dropped
        // whole — never a dangling tool call without its result.
        assertTrue(toolMessages.size < 6, "expected rounds to be dropped, got ${toolMessages.size}")
        assertTrue(toolMessages.isNotEmpty())
        assertTrue(toolMessages.sumOf { it.content.length } <= 20000)
        assertTrue(toolMessages.all { it.content.length in 4000..4200 })
        assertTrue(toolMessages.first().content.contains("已截断"))
    }
}
