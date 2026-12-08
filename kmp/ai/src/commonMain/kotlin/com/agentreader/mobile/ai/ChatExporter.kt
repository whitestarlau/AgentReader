package com.agentreader.mobile.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ChatExportFormat(val extension: String, val mimeType: String) {
    Markdown("md", "text/markdown"),
    Html("html", "text/html"),
    Json("json", "application/json"),
}

/** Renders a conversation to a file; the rules are a smaller version of the desktop exporter. */
object ChatExporter {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    fun export(
        documentTitle: String,
        conversationTitle: String,
        rows: List<StoredMessage>,
        format: ChatExportFormat,
    ): String = when (format) {
        ChatExportFormat.Markdown -> markdown(documentTitle, conversationTitle, rows)
        ChatExportFormat.Html -> html(documentTitle, conversationTitle, rows)
        ChatExportFormat.Json -> json(documentTitle, conversationTitle, rows)
    }

    private fun markdown(documentTitle: String, conversationTitle: String, rows: List<StoredMessage>): String = buildString {
        appendLine("---")
        appendLine("document: \"${documentTitle.replace("\"", "\\\"")}\"")
        appendLine("conversation: \"${conversationTitle.replace("\"", "\\\"")}\"")
        appendLine("messages: ${rows.size}")
        appendLine("---")
        appendLine()
        for (row in rows) {
            when (row.role) {
                "user" -> {
                    appendLine("## 你")
                    appendLine()
                    appendLine(row.content)
                    appendLine()
                }
                "assistant" -> {
                    if (row.content.isNotBlank()) {
                        appendLine("## 助手")
                        appendLine()
                        appendLine(row.content)
                        appendLine()
                    }
                    if (row.timeline.isNotEmpty()) {
                        for (item in row.timeline) markdownItem(item)
                    }
                    for (call in row.toolCalls) {
                        appendLine("<details><summary>工具调用：${call.name}</summary>")
                        appendLine()
                        appendLine("```json")
                        appendLine(call.arguments)
                        appendLine("```")
                        appendLine()
                        appendLine("</details>")
                        appendLine()
                    }
                }
                "tool" -> {
                    appendLine("> 工具结果（${row.name ?: ""}）：")
                    for (line in row.content.lines()) appendLine("> $line")
                    appendLine()
                }
            }
        }
    }

    private fun html(documentTitle: String, conversationTitle: String, rows: List<StoredMessage>): String = buildString {
        appendLine("<!doctype html>")
        appendLine("<html><head><meta charset=\"utf-8\"><title>${escape(documentTitle)}</title>")
        appendLine("<style>body{font-family:-apple-system,Segoe UI,sans-serif;max-width:760px;margin:32px auto;padding:0 16px;line-height:1.6;color:#1f1f1f}h2{margin-top:28px}pre{background:#f4f4f4;padding:8px;overflow-x:auto}blockquote{border-left:3px solid #ccc;margin-left:0;padding-left:12px;color:#555}</style>")
        appendLine("</head><body>")
        appendLine("<h1>${escape(documentTitle)} · ${escape(conversationTitle)}</h1>")
        for (row in rows) {
            when (row.role) {
                "user" -> appendLine("<h2>你</h2><p>${escape(row.content).replace("\n", "<br>")}</p>")
                "assistant" -> {
                    if (row.content.isNotBlank()) appendLine("<h2>助手</h2><p>${escape(row.content).replace("\n", "<br>")}</p>")
                    for (item in row.timeline) {
                        when (item) {
                            is TimelineItem.Reasoning -> appendLine(
                                "<details><summary>思考</summary><pre>${escape(item.content)}</pre></details>",
                            )
                            is TimelineItem.Tool -> {
                                appendLine("<details><summary>工具调用：${escape(item.name)}</summary><pre>${escape(item.args)}</pre>")
                                item.result?.let { appendLine("<pre>${escape(it)}</pre>") }
                                appendLine("</details>")
                            }
                        }
                    }
                    for (call in row.toolCalls) {
                        appendLine("<details><summary>工具调用：${escape(call.name)}</summary><pre>${escape(call.arguments)}</pre></details>")
                    }
                }
                "tool" -> appendLine("<blockquote>${escape(row.content).replace("\n", "<br>")}</blockquote>")
            }
        }
        appendLine("</body></html>")
    }

    private fun json(documentTitle: String, conversationTitle: String, rows: List<StoredMessage>): String =
        json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            buildJsonObject {
                put("document", documentTitle)
                put("conversation", conversationTitle)
                put(
                    "messages",
                    JsonArray(
                        rows.map { row ->
                            buildJsonObject {
                                put("role", row.role)
                                put("content", row.content)
                                if (row.toolCalls.isNotEmpty()) {
                                    put(
                                        "toolCalls",
                                        JsonArray(
                                            row.toolCalls.map { call ->
                                                buildJsonObject {
                                                    put("id", call.id)
                                                    put("name", call.name)
                                                    put("arguments", call.arguments)
                                                }
                                            },
                                        ),
                                    )
                                }
                                row.toolCallId?.let { put("toolCallId", it) }
                                if (row.timeline.isNotEmpty()) {
                                    put(
                                        "timeline",
                                        JsonArray(
                                            row.timeline.map { item ->
                                                buildJsonObject {
                                                    when (item) {
                                                        is TimelineItem.Reasoning -> {
                                                            put("kind", "reasoning")
                                                            put("content", item.content)
                                                        }
                                                        is TimelineItem.Tool -> {
                                                            put("kind", "tool")
                                                            put("id", item.id)
                                                            put("name", item.name)
                                                            put("args", item.args)
                                                            item.result?.let { put("result", it) }
                                                            put("pending", item.pending)
                                                        }
                                                    }
                                                }
                                            },
                                        ),
                                    )
                                }
                            }
                        },
                    ),
                )
            },
        )

    private fun StringBuilder.markdownItem(item: TimelineItem) {
        when (item) {
            is TimelineItem.Reasoning -> {
                appendLine("<details><summary>思考</summary>")
                appendLine()
                appendLine(item.content)
                appendLine()
                appendLine("</details>")
                appendLine()
            }
            is TimelineItem.Tool -> {
                appendLine("<details><summary>工具调用：${item.name}</summary>")
                appendLine()
                appendLine("```json")
                appendLine(item.args)
                appendLine("```")
                item.result?.let {
                    appendLine()
                    appendLine("```")
                    appendLine(it.take(4000))
                    appendLine("```")
                }
                appendLine()
                appendLine("</details>")
                appendLine()
            }
        }
    }

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
