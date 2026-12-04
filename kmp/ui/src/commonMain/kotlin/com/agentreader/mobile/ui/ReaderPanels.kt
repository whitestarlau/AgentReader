package com.agentreader.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TocSheet(
    entries: List<OutlineEntry>,
    onPick: (OutlineEntry) -> Unit,
    onDismiss: () -> Unit,
    /** Index of the section the reader is in, so the list opens at it and marks it. */
    currentIndex: Int = -1,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        if (entries.isEmpty()) {
            Text("这个文档没有目录", modifier = Modifier.padding(24.dp))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(bottom = 24.dp),
                state = rememberLazyListState(
                    // Open the list where the reader is, not at the cover.
                    initialFirstVisibleItemIndex = (currentIndex - 2).coerceAtLeast(0),
                ),
            ) {
                itemsIndexed(entries) { index, entry ->
                    val isCurrent = index == currentIndex
                    ListItem(
                        headlineContent = {
                            Text(
                                entry.title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Unspecified,
                            )
                        },
                        supportingContent = { Text(outlineLocation(entry)) },
                        modifier = Modifier
                            .padding(start = (entry.depth.coerceIn(0, 6) * 16).dp)
                            .clickable { onPick(entry) },
                    )
                }
            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchSheet(
    document: LoadedDocument,
    onPick: (SearchResult, List<SearchResult>) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("搜索全文") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
            if (searching) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
            }
            if (searched && results.isEmpty()) {
                Text("没有匹配", modifier = Modifier.padding(top = 16.dp))
            }
            if (results.isNotEmpty()) {
                Text(
                    "找到 ${results.size} 处",
                    modifier = Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(top = 8.dp)) {
                items(results) { hit ->
                    ListItem(
                        headlineContent = {
                            Text(hit.snippet.take(160), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = { Text(hitLocation(hit)) },
                        modifier = Modifier.clickable { onPick(hit, results) },
                    )
                }
            }
        }
    }
}

private fun hitLocation(hit: SearchResult): String {
    val chapter = hit.chapter
    return if (chapter != null) "第 ${chapter + 1} 章" else if (hit.page >= 1) "第 ${hit.page} 页" else ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnotationsSheet(
    annotations: List<Annotation>,
    onPick: (Annotation) -> Unit,
    onDelete: (Annotation) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        if (annotations.isEmpty()) {
            Text("还没有标注", modifier = Modifier.padding(24.dp))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(bottom = 24.dp),
            ) {
                items(annotations, key = { it.id }) { annotation ->
                    ListItem(
                        headlineContent = {
                            Text(
                                annotation.text?.takeIf { it.isNotBlank() } ?: "（无文本）",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = { Text(annotationLocation(annotation)) },
                        trailingContent = {
                            TextButton(onClick = { onDelete(annotation) }) { Text("删除") }
                        },
                        modifier = Modifier.clickable { onPick(annotation) },
                    )
                }
            }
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
