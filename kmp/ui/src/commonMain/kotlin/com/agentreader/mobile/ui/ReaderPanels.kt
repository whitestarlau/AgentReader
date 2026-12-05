package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.LoadedDocument
import com.agentreader.mobile.engine.OutlineEntry
import com.agentreader.mobile.engine.SearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The outline entry the reader is currently inside.
 *
 * "Inside" is the last entry at or before the current position — an outline lists the *start* of
 * each section, so anything after that start and before the next one belongs to it. `-1` means the
 * reader is before the first entry (front matter, a cover…).
 */
fun currentOutlineIndex(entries: List<OutlineEntry>, chapter: Int?, page: Int?): Int {
    if (entries.isEmpty()) return -1
    val byChapter = chapter != null && entries.any { it.chapter != null }
    var found = -1
    for ((index, entry) in entries.withIndex()) {
        val reached = if (byChapter) {
            val target = entry.chapter ?: continue
            target <= chapter
        } else {
            val target = entry.page ?: continue
            page != null && target <= page
        }
        if (reached) found = index else if (found >= 0) break
    }
    return found
}

@Composable
fun TocContent(
    entries: List<OutlineEntry>,
    currentIndex: Int,
    onPick: (OutlineEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) {
        ArEmptyState(
            icon = ArIcon.Toc,
            title = "这个文档没有目录",
            body = "PDF 书签或 EPUB 的章节信息会显示在这里。",
            modifier = modifier,
        )
        return
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0),
    )
    LazyColumn(modifier.fillMaxSize(), state = listState) {
        itemsIndexed(entries) { index, entry ->
            val isCurrent = index == currentIndex
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(entry) }
                    .padding(
                        start = 14.dp + (entry.depth.coerceIn(0, 6) * 14).dp,
                        end = 14.dp,
                        top = 10.dp,
                        bottom = 10.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(3.dp, 18.dp)
                        .clip(CircleShape)
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary else Color.Transparent,
                        ),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        outlineLocation(entry),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalArColors.current.textMuted,
                    )
                }
            }
            ArDivider(Modifier.padding(start = 25.dp))
        }
    }
}

private fun outlineLocation(entry: OutlineEntry): String {
    val chapter = entry.chapter
    val page = entry.page
    return when {
        chapter != null -> "第 ${chapter + 1} 章"
        page != null -> "第 $page 页"
        else -> ""
    }
}

@Composable
fun SearchContent(
    document: LoadedDocument,
    onPick: (SearchResult, List<SearchResult>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    LaunchedEffect(query) {
        val needle = query.trim()
        if (needle.length < 2) {
            results = emptyList()
            searched = false
            return@LaunchedEffect
        }
        delay(350)
        searching = true
        results = withContext(Dispatchers.Default) { document.search(needle, 100) }
        searching = false
        searched = true
    }

    Column(modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            ArSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索全文",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (searching) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (searched) {
            Text(
                if (results.isEmpty()) "没有匹配" else "找到 ${results.size} 处",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = LocalArColors.current.textMuted,
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(results) { hit ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(hit, results) }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        hit.snippet.take(180),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        hitLocation(hit),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalArColors.current.textMuted,
                    )
                }
                ArDivider()
            }
        }
    }
}

private fun hitLocation(hit: SearchResult): String {
    val chapter = hit.chapter
    return if (chapter != null) "第 ${chapter + 1} 章" else if (hit.page >= 1) "第 ${hit.page} 页" else ""
}

@Composable
fun AnnotationsContent(
    annotations: List<Annotation>,
    onPick: (Annotation) -> Unit,
    onDelete: (Annotation) -> Unit,
    modifier: Modifier = Modifier,
    showBook: ((Annotation) -> String?)? = null,
) {
    if (annotations.isEmpty()) {
        ArEmptyState(
            icon = ArIcon.Notes,
            title = "还没有标注",
            body = "选中正文或拖出矩形，就能留下第一条标注。",
            modifier = modifier,
        )
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        items(annotations, key = { it.id }) { annotation ->
            val accent = parseHexColor(annotation.color) ?: MaterialTheme.colorScheme.primary
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(annotation) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .padding(top = 3.dp)
                        .size(3.dp, 38.dp)
                        .clip(CircleShape)
                        .background(accent),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        annotation.text?.takeIf { it.isNotBlank() } ?: "（矩形框选）",
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            annotationLocation(annotation),
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalArColors.current.textMuted,
                        )
                        showBook?.invoke(annotation)?.let { title ->
                            Text(
                                "· $title",
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalArColors.current.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                ArIconButton(
                    ArIcon.Trash,
                    "删除标注",
                    onClick = { onDelete(annotation) },
                    size = 34.dp,
                    tint = LocalArColors.current.textMuted,
                )
            }
            ArDivider()
        }
    }
}

private fun annotationLocation(annotation: Annotation): String {
    val chapter = annotation.chapter
    return if (chapter != null) {
        "第 ${chapter + 1} 章"
    } else {
        "第 ${annotation.page} 页"
    }
}

/**
 * 显示: page theme, reflow typography and — for PDFs — zoom.
 *
 * Theme applies to every document; font size only moves reflowable books, because a PDF's type size
 * is part of the page. Passing [zoomPercent] shows the PDF controls instead of a dead end.
 */
@Composable
fun DisplayContent(
    appearance: ReaderAppearance,
    isReflowable: Boolean,
    onChange: (ReaderAppearance) -> Unit,
    modifier: Modifier = Modifier,
    zoomPercent: Int? = null,
    onZoomIn: (() -> Unit)? = null,
    onZoomOut: (() -> Unit)? = null,
    onZoomReset: (() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("页面", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (theme in ReaderAppearanceTheme.entries) {
                val selected = appearance.theme == theme
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(76.dp, 58.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(Color(ReaderAppearanceColors.pageBackground(theme)))
                            .clickable { onChange(appearance.copy(theme = theme)) }
                            .padding(10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(3) { index ->
                                Box(
                                    Modifier
                                        .fillMaxWidth(if (index == 2) 0.62f else 1f)
                                        .height(3.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (theme == ReaderAppearanceTheme.Dark) {
                                                Color(0xFFD6D6D6)
                                            } else {
                                                Color(0xFF1C1B19)
                                            }.copy(alpha = 0.45f),
                                        ),
                                )
                            }
                        }
                        if (selected) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                ArIconGlyph(ArIcon.Check, Modifier.size(10.dp), MaterialTheme.colorScheme.onPrimary, 3f)
                            }
                        }
                    }
                    Text(
                        theme.label,
                        modifier = Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary else LocalArColors.current.textMuted,
                    )
                }
            }
        }

        if (isReflowable) {
            ArDivider()
            Text("字号", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArButton(
                    "A−",
                    onClick = {
                        onChange(
                            appearance.copy(
                                fontScale = (appearance.fontScale - ReaderAppearancePreference.STEP)
                                    .coerceAtLeast(ReaderAppearancePreference.MIN_SCALE),
                            ),
                        )
                    },
                    tone = ArButtonTone.Outline,
                    size = ArButtonSize.Small,
                )
                Text(
                    "${(appearance.fontScale * 100).toInt()}%",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                ArButton(
                    "A+",
                    onClick = {
                        onChange(
                            appearance.copy(
                                fontScale = (appearance.fontScale + ReaderAppearancePreference.STEP)
                                    .coerceAtMost(ReaderAppearancePreference.MAX_SCALE),
                            ),
                        )
                    },
                    tone = ArButtonTone.Outline,
                    size = ArButtonSize.Small,
                )
            }
            Text(
                "字号改变会重新排版，并回到原来的位置。",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )

            Text("字体", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (choice in ReaderFontChoice.entries) {
                    ArChip(choice.label, appearance.font == choice, { onChange(appearance.copy(font = choice)) })
                }
            }

            Text("行距", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (value in ReaderAppearancePreference.LINE_HEIGHTS) {
                    ArChip(
                        "${value}×",
                        abs(appearance.lineHeight - value) < 0.01f,
                        { onChange(appearance.copy(lineHeight = value)) },
                    )
                }
            }
        } else {
            ArDivider()
            Text("缩放", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArButton("−", { onZoomOut?.invoke() }, tone = ArButtonTone.Outline, size = ArButtonSize.Small)
                Text(
                    "${zoomPercent ?: 100}%",
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                ArButton("+", { onZoomIn?.invoke() }, tone = ArButtonTone.Outline, size = ArButtonSize.Small)
            }
            ArInlineAction("重置缩放", { onZoomReset?.invoke() }, color = MaterialTheme.colorScheme.primary)
            Text(
                "PDF 的字号是页面的一部分，改不了；用缩放看小字。",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
    }
}
