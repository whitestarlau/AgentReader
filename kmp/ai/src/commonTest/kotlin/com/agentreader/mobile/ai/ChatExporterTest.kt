package com.agentreader.mobile.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertTrue

class ChatExporterTest {

    private val rows = listOf(
        StoredMessage(id = "m1", timestamp = 1, role = "user", content = "你好"),
        StoredMessage(
            id = "m2",
            timestamp = 2,
            role = "assistant",
            content = "**答案**",
            toolCalls = listOf(ToolCall("c1", "read_page", "{\"page\":1}")),
        ),
        StoredMessage(id = "m3", timestamp = 3, role = "tool", content = "PAGE TEXT", toolCallId = "c1", name = "read_page"),
    )

    @Test
    fun markdownHasSectionsAndToolDetails() {
        val text = ChatExporter.export("Book", "默认对话", rows, ChatExportFormat.Markdown)
        assertTrue(text.contains("## 你"))
        assertTrue(text.contains("## 助手"))
        assertTrue(text.contains("工具调用：read_page"))
        assertTrue(text.contains("> 工具结果"))
    }

    @Test
    fun htmlEscapesContent() {
        val text = ChatExporter.export("Book", "对话", rows + StoredMessage("m4", 4, "user", "<b>x</b>"), ChatExportFormat.Html)
        assertTrue(text.contains("&lt;b&gt;x&lt;/b&gt;"))
        assertTrue(text.contains("<h2>你</h2>"))
    }

    @Test
    fun jsonCarriesRolesAndToolCalls() {
        val text = ChatExporter.export("Book", "对话", rows, ChatExportFormat.Json)
        val root = Json.parseToJsonElement(text).jsonObject
        assertTrue(root["messages"].toString().contains("\"role\":\"assistant\""))
        assertTrue(root["messages"].toString().contains("\"toolCalls\""))
        assertTrue(root["document"].toString().contains("Book"))
    }

    @Test
    fun markdownFoldsTheTimelineLikeTheDesktopExporter() {
        val rows = listOf(
            StoredMessage(id = "m1", timestamp = 1, role = "user", content = "你好"),
            StoredMessage(
                id = "m2",
                timestamp = 2,
                role = "assistant",
                content = "答案",
                timeline = listOf(
                    TimelineItem.Reasoning("想一想"),
                    TimelineItem.Tool("c1", "read_page", "{\"page\":1}", result = "PAGE TEXT", pending = false),
                ),
            ),
        )
        val text = ChatExporter.export("Book", "对话", rows, ChatExportFormat.Markdown)

        assertTrue(text.contains("<summary>思考</summary>"))
        assertTrue(text.contains("<summary>工具调用：read_page</summary>"))
        assertTrue(text.contains("PAGE TEXT"))
    }
}
