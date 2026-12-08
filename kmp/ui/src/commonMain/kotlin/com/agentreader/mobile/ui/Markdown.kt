package com.agentreader.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

/** Which kind of block one line group turned into. */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: AnnotatedString) : MdBlock
    data class Paragraph(val text: AnnotatedString) : MdBlock
    data class Code(val text: String) : MdBlock
    data class Bullet(val text: AnnotatedString) : MdBlock
    data class Quote(val text: AnnotatedString) : MdBlock
    data object Rule : MdBlock
}

/**
 * A small Markdown reader: enough for chat answers (headings, lists, quotes, fenced code,
 * bold/italic/inline code/links), without pulling in a renderer dependency.
 */
fun parseMarkdown(source: String): List<MdBlock> {
    val blocks = ArrayList<MdBlock>()
    val lines = source.replace("\r\n", "\n").split("\n")
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        when {
            line.startsWith("```") -> {
                val code = StringBuilder()
                index++
                while (index < lines.size && !lines[index].startsWith("```")) {
                    code.appendLine(lines[index])
                    index++
                }
                if (index < lines.size) index++
                blocks += MdBlock.Code(code.toString().trimEnd())
            }
            line.startsWith("#") -> {
                val level = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
                blocks += MdBlock.Heading(level, inlineMarkdown(line.drop(level).trim()))
                index++
            }
            line.startsWith(">") -> {
                val quote = StringBuilder()
                while (index < lines.size && lines[index].startsWith(">")) {
                    quote.appendLine(lines[index].removePrefix(">").trim())
                    index++
                }
                blocks += MdBlock.Quote(inlineMarkdown(quote.toString().trim()))
            }
            line.startsWith("- ") || line.startsWith("* ") -> {
                blocks += MdBlock.Bullet(inlineMarkdown(line.drop(2)))
                index++
            }
            line.trim() == "---" -> {
                blocks += MdBlock.Rule
                index++
            }
            line.isBlank() -> index++
            else -> {
                val paragraph = StringBuilder()
                while (
                    index < lines.size &&
                    lines[index].isNotBlank() &&
                    !lines[index].startsWith("#") &&
                    !lines[index].startsWith("```") &&
                    !lines[index].startsWith(">") &&
                    !lines[index].startsWith("- ") &&
                    !lines[index].startsWith("* ")
                ) {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(lines[index].trim())
                    index++
                }
                blocks += MdBlock.Paragraph(inlineMarkdown(paragraph.toString()))
            }
        }
    }
    return blocks
}

/** Inline spans: **bold**, *italic*, `code`, ~~strike~~, [text](url). */
fun inlineMarkdown(text: String, linkColor: Color = Color(0xFF7FB2F0)): AnnotatedString = buildAnnotatedString {
    val plain = StringBuilder()
    fun flush() {
        if (plain.isNotEmpty()) {
            append(plain.toString())
            plain.clear()
        }
    }
    var index = 0
    while (index < text.length) {
        when {
            text.startsWith("**", index) -> {
                val end = text.indexOf("**", index + 2)
                if (end > 0) {
                    flush()
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(text.substring(index + 2, end))
                    pop()
                    index = end + 2
                    continue
                }
            }
            text.startsWith("~~", index) -> {
                val end = text.indexOf("~~", index + 2)
                if (end > 0) {
                    flush()
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    append(text.substring(index + 2, end))
                    pop()
                    index = end + 2
                    continue
                }
            }
            text[index] == '`' -> {
                val end = text.indexOf('`', index + 1)
                if (end > 0) {
                    flush()
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x22000000)))
                    append(text.substring(index + 1, end))
                    pop()
                    index = end + 1
                    continue
                }
            }
            text[index] == '[' -> {
                val close = text.indexOf(']', index)
                if (close > 0 && close + 1 < text.length && text[close + 1] == '(') {
                    val paren = text.indexOf(')', close + 2)
                    if (paren > 0) {
                        flush()
                        pushStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                        append(text.substring(index + 1, close))
                        pop()
                        index = paren + 1
                        continue
                    }
                }
            }
            text[index] == '*' -> {
                val end = text.indexOf('*', index + 1)
                if (end > 0) {
                    flush()
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(text.substring(index + 1, end))
                    pop()
                    index = end + 1
                    continue
                }
            }
        }
        plain.append(text[index])
        index++
    }
    flush()
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    // Parsed once per answer, not once per composition: a streaming bubble recomposes on every
    // token, and the transcript re-composes as the list scrolls.
    val blocks = remember(text) { parseMarkdown(text) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is MdBlock.Heading -> Text(
                    block.text,
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                )
                is MdBlock.Paragraph -> Text(block.text, style = MaterialTheme.typography.bodyMedium)
                is MdBlock.Code -> Surface(
                    color = Color(0xFF1A1A1A),
                    contentColor = Color(0xFFE8E8E8),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        block.text,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(8.dp),
                    )
                }
                is MdBlock.Bullet -> Row {
                    Text("•  ", style = MaterialTheme.typography.bodyMedium)
                    Text(block.text, style = MaterialTheme.typography.bodyMedium)
                }
                is MdBlock.Quote -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(20.dp)
                            .background(Color(0xFF7FB2F0)),
                    )
                    Text(block.text, style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic))
                }
                MdBlock.Rule -> HorizontalDivider()
            }
        }
    }
}
