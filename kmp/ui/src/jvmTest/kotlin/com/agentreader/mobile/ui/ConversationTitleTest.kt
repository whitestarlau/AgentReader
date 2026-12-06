package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A conversation is named after its first real question, so the switcher does not read
 * "新对话 / 新对话 2 / 新对话 3" and force the user to open each one to find out what it was.
 */
class ConversationTitleTest {

    @Test
    fun firstLineOfTheQuestionBecomesTheTitle() {
        assertEquals("总结这一章", conversationTitleFrom("总结这一章"))
        assertEquals("总结这一章", conversationTitleFrom("  总结这一章  \n\n还有别的吗"))
        assertEquals("第一行", conversationTitleFrom("第一行\n第二行"))
    }

    @Test
    fun whitespaceIsFlattened() {
        assertEquals("作者 的 三个 论点", conversationTitleFrom("作者    的  三个\t论点"))
    }

    @Test
    fun aQuotedPassageIsSkipped() {
        val quoted = """
            【引用原文】
            伯克希尔·哈撒韦的每股账面价值在 2016 年增长了 10.7%。

            这段话什么意思？
        """.trimIndent()
        // The quote is what the reader inserted; the question is what the user actually asked.
        assertEquals("这段话什么意思？", conversationTitleFrom(quoted))
    }

    @Test
    fun longQuestionsAreCutAtTwentyCharacters() {
        val question = "请把这一章的论证结构拆开讲一遍，并指出作者没有说清楚的地方"
        val title = conversationTitleFrom(question)
        assertEquals(21, title.length)
        assertTrue(title.endsWith("…"))
        assertEquals(question.take(20), title.dropLast(1))
    }

    @Test
    fun textWithoutAnyContentHasNoTitle() {
        assertEquals("", conversationTitleFrom(""))
        assertEquals("", conversationTitleFrom("   \n\n  "))
        assertEquals("", conversationTitleFrom("【引用原文】\n只有引用"))
    }

    @Test
    fun onlyPlaceholderTitlesGetRenamed() {
        assertTrue("新对话" in ConversationPlaceholderTitles)
        assertTrue("默认对话" in ConversationPlaceholderTitles)
        assertTrue("" in ConversationPlaceholderTitles)
        assertFalse("总结这一章" in ConversationPlaceholderTitles)
        assertFalse("paper notes" in ConversationPlaceholderTitles)
    }
}
