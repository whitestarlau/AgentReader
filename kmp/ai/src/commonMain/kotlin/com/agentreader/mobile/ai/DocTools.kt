package com.agentreader.mobile.ai

import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import io.github.yuroyami.kitepdf.core.KiteLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Document tools the model may call, the same set the desktop app exposes to its chat loop
 * (minus skills and web search, which are not wired yet). Everything runs on
 * [Dispatchers.Default] because laying out a page can block.
 */
class DocTools(private val document: LoadedDocument) : ToolBox {

    private val json = Json { ignoreUnknownKeys = true }

    override val definitions: List<ToolDefinition> = listOf(
        ToolDefinition(
            name = "get_document_info",
            description = "文档标题、格式、页数/章数、目录前几条。",
            parameters = buildJsonObject { put("type", "object"); put("properties", buildJsonObject {}) },
        ),
        ToolDefinition(
            name = "read_page",
            description = "读取指定页的正文（PDF）。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject { put("page", buildJsonObject { put("type", "integer"); put("description", "1 开始的页码") }) })
                put("required", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("page"))))
            },
        ),
        ToolDefinition(
            name = "read_chapter",
            description = "读取指定章节的正文（EPUB，1 开始）。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject { put("chapter", buildJsonObject { put("type", "integer"); put("description", "1 开始的章号") }) })
                put("required", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("chapter"))))
            },
        ),
        ToolDefinition(
            name = "search_document",
            description = "全文检索，返回命中页码/章号与片段。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("query", buildJsonObject { put("type", "string") })
                    put("limit", buildJsonObject { put("type", "integer"); put("description", "默认 8") })
                })
                put("required", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("query"))))
            },
        ),
        ToolDefinition(
            name = "locate_text",
            description = "找一段文字第一次出现的位置（页码或章号）。",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject { put("text", buildJsonObject { put("type", "string") }) })
                put("required", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("text"))))
            },
        ),
    )

    override suspend fun execute(name: String, argumentsJson: String): String = withContext(Dispatchers.Default) {
        val args = runCatching { json.parseToJsonElement(argumentsJson).jsonObject }.getOrDefault(JsonObject(emptyMap()))
        when (name) {
            "get_document_info" -> documentInfo()
            "read_page" -> {
                val page = args["page"]?.jsonPrimitive?.intOrNull ?: return@withContext "缺少 page 参数"
                if (!document.isPdf) return@withContext "这是 EPUB，请用 read_chapter"
                val index = (page - 1).coerceIn(0, (document.pageCount() - 1).coerceAtLeast(0))
                document.text(KiteLocation(0, index)).ifBlank { "该页没有文本" }
            }
            "read_chapter" -> {
                val chapter = args["chapter"]?.jsonPrimitive?.intOrNull ?: return@withContext "缺少 chapter 参数"
                val index = (chapter - 1).coerceIn(0, (document.kite.chapterCount - 1).coerceAtLeast(0))
                document.text(KiteLocation(index, 0)).ifBlank { "该章没有文本" }
            }
            "search_document" -> {
                val query = args["query"]?.jsonPrimitive?.content ?: return@withContext "缺少 query 参数"
                val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 8
                val hits = document.search(query, limit.coerceIn(1, 30))
                if (hits.isEmpty()) "没有找到「$query」" else hits.joinToString("\n") { hit ->
                    val chapter = hit.chapter
                    val where = if (chapter != null) "第 ${chapter + 1} 章" else "第 ${hit.page} 页"
                    "$where：${hit.snippet.take(120)}"
                }
            }
            "locate_text" -> {
                val text = args["text"]?.jsonPrimitive?.content ?: return@withContext "缺少 text 参数"
                val hit = document.search(text, 1).firstOrNull() ?: return@withContext "没有找到这段文字"
                val chapter = hit.chapter
                if (chapter != null) "第 ${chapter + 1} 章，第 ${hit.pageInChapter ?: 0} 页" else "第 ${hit.page} 页"
            }
            else -> "Unknown tool: $name"
        }
    }

    private fun documentInfo(): String {
        val info = document.info()
        val outline = document.outline().take(12)
        return buildString {
            appendLine("标题：${info.title}")
            appendLine("格式：${info.format}，页数 ${info.pageCount}，章数 ${document.kite.chapterCount}")
            if (outline.isNotEmpty()) {
                appendLine("目录：")
                for (entry in outline) appendLine("- " + entry.title + " " + locationLabel(entry))
            }
        }.trim()
    }

    private fun locationLabel(entry: OutlineEntry): String {
        val chapter = entry.chapter
        val page = entry.page
        return when {
            chapter != null -> "（第 ${chapter + 1} 章）"
            page != null -> "（第 $page 页）"
            else -> ""
        }
    }
}
