package com.agentreader.mobile.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.engine.DocMeta
import com.agentreader.mobile.sync.SettingsFile

/**
 * The shelf prototype: continue-reading card, filter chips, search and a responsive grid.
 * It is deliberately just the tab body; [AgentReaderApp] owns the bottom bar / rail.
 */
@Composable
fun ShelfScreen(
    state: ReaderAppState,
    covers: CoverCache,
    onPickFile: () -> Unit,
    shelfSettings: SettingsFile?,
    modifier: Modifier = Modifier,
    /** Screenshot / deep-link entry: preselect a book so the desktop inspector has something to show. */
    initialSelection: String? = null,
) {
    val width = LocalArWidth.current
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(shelfSettings?.let { ShelfPreference.read(it) } ?: ShelfSort.Recent) }
    var filter by remember { mutableStateOf(ShelfFilter.All) }
    var sortMenu by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DocMeta?>(null) }
    var view by remember {
        mutableStateOf(shelfSettings?.let { ShelfPreference.readView(it) } ?: ShelfView.Grid)
    }
    // The desktop window has room for an inspector, so a single click selects and a double click
    // opens; phones and tablets keep "tap it, it opens".
    val isDesktop = width == ArWidth.Desktop
    var selectedId by remember { mutableStateOf(initialSelection) }

    // `hasOriginal` touches the file system, so resolve cloud-only books once per shelf change
    // instead of once per filter per recomposition.
    val cloudOnlyIds = remember(state.docs, state.engine) {
        state.docs.filter { !state.engine.library.hasOriginal(it.id) }
            .mapTo(mutableSetOf()) { it.id }
    }
    val isCloudOnly: (DocMeta) -> Boolean = { it.id in cloudOnlyIds }
    val visible = remember(state.docs, query, sort, filter, cloudOnlyIds) {
        ShelfList.apply(
            docs = state.docs,
            query = query,
            sort = sort,
            filter = filter,
            isCloudOnly = isCloudOnly,
        )
    }
    val countFor = { option: ShelfFilter ->
        ShelfList.apply(
            docs = state.docs,
            query = query,
            sort = sort,
            filter = option,
            isCloudOnly = isCloudOnly,
        ).size
    }
    val selected = remember(visible, selectedId) { visible.firstOrNull { it.id == selectedId } }
    val selectedCloudOnly = selected?.let { it.id in cloudOnlyIds } ?: false
    val selectedAnnotations = remember(selected?.id) {
        selected?.let { meta ->
            runCatching { state.engine.library.annotations(meta.id) }.getOrDefault(emptyList())
        } ?: emptyList()
    }
    val continueReading = remember(state.docs, query, filter) {
        if (query.isNotBlank() || filter != ShelfFilter.All) {
            null
        } else {
            state.docs
                .filter { it.positionUpdatedAt != null && !it.isFinished() }
                .maxByOrNull { it.positionUpdatedAt ?: 0L }
        }
    }

    if (state.docs.isEmpty()) {
        ArEmptyState(
            icon = ArIcon.Book,
            title = "书架还是空的",
            body = "导入 PDF 或 EPUB，标注与进度会和桌面版共用同一份书库。",
            modifier = modifier,
        ) {
            ArButton("导入文档", onPickFile, icon = ArIcon.Plus)
        }
        return
    }

    Row(modifier.fillMaxSize()) {
    Box(Modifier.weight(1f).fillMaxHeight()) {
    LazyVerticalGrid(
        columns = when {
            view == ShelfView.List -> GridCells.Fixed(1)
            width == ArWidth.Phone -> GridCells.Fixed(2)
            else -> GridCells.Adaptive(150.dp)
        },
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = if (width == ArWidth.Phone) 12.dp else 20.dp,
            bottom = if (width == ArWidth.Phone) 112.dp else 40.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(if (width == ArWidth.Phone) 16.dp else 20.dp),
        // Rows are stacked lists of one line each; covers need the airy spacing, rows do not.
        verticalArrangement = Arrangement.spacedBy(if (view == ShelfView.List) 6.dp else 22.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ArPageHead(
                title = "书架",
                subtitle = if (state.docs.isNotEmpty()) "共 ${state.docs.size} 本 · ${countFor(filter)} 本显示" else null,
                actions = {
                    ArIconButton(
                        if (view == ShelfView.List) ArIcon.Grid else ArIcon.Rows,
                        if (view == ShelfView.List) "网格视图" else "列表视图",
                        onClick = {
                            val next = if (view == ShelfView.List) ShelfView.Grid else ShelfView.List
                            view = next
                            shelfSettings?.let { ShelfPreference.writeView(it, next) }
                        },
                    )
                    ArIconButton(ArIcon.Sort, "排序", onClick = { sortMenu = true })
                    Box {
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            for (option in ShelfSort.entries) {
                                DropdownMenuItem(
                                    text = { Text(if (option == sort) "✓ ${option.label}" else option.label) },
                                    onClick = {
                                        sortMenu = false
                                        sort = option
                                        shelfSettings?.let { ShelfPreference.write(it, option) }
                                    },
                                )
                            }
                        }
                    }
                },
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            ArSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索书名或文件名",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(ShelfFilter.entries.toList()) { option ->
                    ArChip(
                        text = option.label,
                        count = countFor(option),
                        selected = filter == option,
                        onClick = { filter = option },
                    )
                }
            }
        }

        continueReading?.let { meta ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                ContinueReadingCard(
                    meta = meta,
                    cover = covers.peek(meta.id),
                    onRequestCover = { covers.request(meta.id) },
                    onOpen = { state.open(meta.id) },
                )
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            ArSectionHeader(
                title = if (query.isBlank()) "全部书籍" else "搜索结果",
                count = visible.size,
                action = {
                    ArInlineAction(
                        text = sort.label,
                        onClick = { sortMenu = true },
                        color = LocalArColors.current.textMuted,
                    )
                },
            )
        }

        if (visible.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "没有符合条件的书",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalArColors.current.textMuted,
                    )
                }
            }
        } else {
            items(visible, key = { it.id }) { meta ->
                val cloudOnly = meta.id in cloudOnlyIds
                val itemSelected = meta.id == selectedId
                val open = { state.open(meta.id) }
                val select = {
                    if (isDesktop) selectedId = meta.id else state.open(meta.id)
                }
                if (view == ShelfView.List) {
                    BookRow(
                        meta = meta,
                        cloudOnly = cloudOnly,
                        selected = itemSelected,
                        cover = if (cloudOnly) null else covers.peek(meta.id),
                        onRequestCover = { if (!cloudOnly) covers.request(meta.id) },
                        onOpen = open,
                        onSelect = select,
                        onDelete = { pendingDelete = meta },
                    )
                } else {
                    BookCell(
                        meta = meta,
                        cloudOnly = cloudOnly,
                        selected = itemSelected,
                        cover = if (cloudOnly) null else covers.peek(meta.id),
                        onRequestCover = { if (!cloudOnly) covers.request(meta.id) },
                        onOpen = open,
                        onSelect = select,
                        onDelete = { pendingDelete = meta },
                    )
                }
            }
        }
    }

    }

    if (isDesktop) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        )
        DesktopShelfInspector(
            meta = selected,
            cloudOnly = selectedCloudOnly,
            annotations = selectedAnnotations,
            totalBooks = state.docs.size,
            readingBooks = state.docs.count { it.positionUpdatedAt != null && !it.isFinished() },
            cover = selected?.let { covers.peek(it.id) },
            onRequestCover = { selected?.let { covers.request(it.id) } },
            onOpen = { selected?.let { state.open(it.id) } },
            onDelete = { selected?.let { pendingDelete = it } },
            modifier = Modifier.width(300.dp).fillMaxHeight(),
        )
    }
    }

    pendingDelete?.let { meta ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这本书？") },
            text = { Text("会连同标注、进度与对话一起删除；云端副本下次同步再处理。") },
            confirmButton = {
                TextButton(onClick = {
                    covers.forget(meta.id)
                    state.remove(meta.id)
                    pendingDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun ContinueReadingCard(
    meta: DocMeta,
    cover: androidx.compose.ui.graphics.ImageBitmap?,
    onRequestCover: () -> Unit,
    onOpen: () -> Unit,
) {
    LaunchedEffect(meta.id) { onRequestCover() }
    ArCard(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                meta = meta,
                bitmap = cover,
                modifier = Modifier
                    .width(if (LocalArWidth.current == ArWidth.Phone) 78.dp else 94.dp)
                    .aspectRatio(0.72f),
                showTitle = false,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "继续阅读",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    meta.displayTitle(),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${meta.ext?.uppercase() ?: "文档"} · ${meta.lastReadLabel()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ArProgressBar(meta.progressFraction(), Modifier.weight(1f))
                    Text(
                        "${(meta.progressFraction() * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalArColors.current.textMuted,
                    )
                }
                ArButton(
                    "继续",
                    onOpen,
                    modifier = Modifier.padding(top = 8.dp),
                    tone = ArButtonTone.Primary,
                    size = ArButtonSize.Small,
                    icon = ArIcon.Play,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookCell(
    meta: DocMeta,
    cloudOnly: Boolean,
    selected: Boolean,
    cover: androidx.compose.ui.graphics.ImageBitmap?,
    onRequestCover: () -> Unit,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(meta.id, cloudOnly) {
        if (!cloudOnly) onRequestCover()
    }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .combinedClickable(onClick = onSelect, onDoubleClick = onOpen),
        ) {
            BookCover(
                meta = meta,
                bitmap = if (cloudOnly) null else cover,
                modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.small),
            )
            if (selected) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.small)
                        .border(2.5.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small),
                )
            }
            if (cloudOnly) {
                Box(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                    ArIconBadge(ArIcon.Cloud, LocalArColors.current.info)
                }
            }
            // A slim progress rail reads better over a cover than a full-height bar.
            if (!cloudOnly && meta.positionUpdatedAt != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 9.dp, vertical = 9.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.32f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(meta.progressFraction())
                            .height(3.dp)
                            .background(Color.White),
                    )
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.46f))
                        .combinedClickable(
                            onClick = { menu = true },
                            onLongClick = { menu = true },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    ArIconGlyph(ArIcon.More, Modifier.size(16.dp), Color.White, 2.2f)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("打开") }, onClick = { menu = false; onOpen() })
                    DropdownMenuItem(text = { Text("删除") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Text(
            meta.displayTitle(),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "${meta.ext?.uppercase() ?: "文档"} · ${if (cloudOnly) "仅云端" else meta.lastReadLabel()}",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The list view of the shelf: one row per book, with room for the title, a progress rail and the
 * same ⋮ menu as the covers. It exists because a 1280dp desktop window fits far more titles in rows.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookRow(
    meta: DocMeta,
    cloudOnly: Boolean,
    selected: Boolean,
    cover: androidx.compose.ui.graphics.ImageBitmap?,
    onRequestCover: () -> Unit,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(meta.id, cloudOnly) { if (!cloudOnly) onRequestCover() }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onSelect, onDoubleClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BookCover(
            meta = meta,
            bitmap = if (cloudOnly) null else cover,
            modifier = Modifier.width(40.dp).aspectRatio(0.72f),
            showTitle = false,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                meta.displayTitle(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "${meta.ext?.uppercase() ?: "文档"} · ${if (cloudOnly) "仅云端" else meta.lastReadLabel()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.onPrimaryContainer.copy(alpha = 0.75f) else LocalArColors.current.textMuted,
                    maxLines = 1,
                )
                if (!cloudOnly && meta.positionUpdatedAt != null) {
                    ArProgressBar(meta.progressFraction(), Modifier.width(90.dp))
                }
            }
        }
        if (!cloudOnly) {
            Text(
                "${(meta.progressFraction() * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = LocalArColors.current.textMuted,
            )
        }
        Box {
            Box(
                Modifier.size(28.dp).clip(CircleShape).clickable { menu = true },
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.More, Modifier.size(16.dp), LocalArColors.current.textMuted, 2.2f)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("打开") }, onClick = { menu = false; onOpen() })
                DropdownMenuItem(text = { Text("删除") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
