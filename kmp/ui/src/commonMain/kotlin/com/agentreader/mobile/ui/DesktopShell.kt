package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.yuroyami.kitepdf.compose.KiteDocLayout

/**
 * Desktop-only shell: a persistent 240dp library sidebar, not the tablet's icon rail, plus a dense
 * status bar. The prototype's desktop window is mouse-and-keyboard first, so labels and counts are
 * always visible.
 */
@Composable
internal fun DesktopAppShell(
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    onPickFile: () -> Unit,
    docCount: Int,
    content: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        DesktopSidebar(tab, onTab, onPickFile)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            DesktopStatusBar(
                left = "本地书库",
                middle = "就绪",
                right = "$docCount 本",
            )
        }
    }
}

@Composable
private fun DesktopSidebar(
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    onPickFile: () -> Unit,
) {
    Row(Modifier.fillMaxHeight()) {
        Column(
            Modifier
                .width(240.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    Modifier.size(28.dp).clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    ArIconGlyph(ArIcon.Book, Modifier.size(17.dp), MaterialTheme.colorScheme.onPrimary, 2.1f)
                }
                Text("AgentReader", style = MaterialTheme.typography.titleSmall)
            }

            Text(
                "书库",
                style = MaterialTheme.typography.labelSmall,
                color = LocalArColors.current.textMuted,
                modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 6.dp),
            )

            for (item in listOf(AppTab.Shelf, AppTab.Notes, AppTab.Chats)) {
                DesktopSideItem(
                    tab = item,
                    selected = tab == item,
                    onClick = { onTab(item) },
                )
            }

            Spacer(Modifier.weight(1f))

            Box(
                Modifier.fillMaxWidth().height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
            )
            DesktopSideButton(ArIcon.Plus, "导入", "⌘I", onPickFile)
            DesktopSideButton(
                ArIcon.Settings,
                "设置",
                "⌘,",
                { onTab(AppTab.Settings) },
                selected = tab == AppTab.Settings,
            )
        }
        Box(
            Modifier.width(1.dp).fillMaxHeight()
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        )
    }
}

@Composable
private fun DesktopSideItem(tab: AppTab, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        ArIconGlyph(
            tab.icon,
            Modifier.size(17.dp),
            if (selected) colors.onPrimaryContainer else LocalArColors.current.textMuted,
            2.0f,
        )
        Text(
            tab.label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun DesktopSideButton(
    icon: ArIcon,
    label: String,
    shortcut: String,
    onClick: () -> Unit,
    selected: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        ArIconGlyph(
            icon,
            Modifier.size(17.dp),
            if (selected) colors.onPrimaryContainer else LocalArColors.current.textMuted,
            2.0f,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            shortcut,
            style = MaterialTheme.typography.labelSmall,
            color = LocalArColors.current.textFaint,
        )
    }
}

/** The 26dp strip the desktop prototype uses for location, zoom and status. */
@Composable
internal fun DesktopStatusBar(
    left: String,
    middle: String? = null,
    right: String? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        ArDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .height(26.dp)
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                left,
                style = MaterialTheme.typography.labelSmall,
                color = LocalArColors.current.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (middle != null) {
                Text(
                    middle,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (right != null) {
                Text(
                    right,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Desktop reader toolbar: breadcrumb, page layout, zoom, read-aloud and the two side-panel toggles.
 * Unlike the tablet's floating bars, this one never collapses, so the page keeps a fixed viewport.
 */
@Composable
internal fun DesktopReaderToolbar(
    title: String,
    subtitle: String,
    layout: KiteDocLayout,
    zoomPercent: Int,
    leftOpen: Boolean,
    chatOpen: Boolean,
    hasTts: Boolean,
    ttsActive: Boolean,
    onBack: () -> Unit,
    onLayout: (KiteDocLayout) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomReset: () -> Unit,
    onTts: () -> Unit,
    onToggleLeft: () -> Unit,
    onToggleChat: () -> Unit,
    onSearch: () -> Unit,
    onAnnotations: () -> Unit,
    onDisplay: () -> Unit,
    onRect: () -> Unit,
    onPlayer: () -> Unit,
    onCycleTheme: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ArIconButton(ArIcon.Back, "返回书架", onBack, size = 34.dp)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                )
            }

            DesktopLayoutSwitch(layout, onLayout)

            Row(
                Modifier
                    .height(30.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArIconButton(ArIcon.ZoomOut, "缩小", onZoomOut, size = 28.dp)
                Text(
                    "$zoomPercent%",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textMuted,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable(onClick = onZoomReset)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
                ArIconButton(ArIcon.ZoomIn, "放大", onZoomIn, size = 28.dp)
            }

            ArIconButton(
                ArIcon.Headphones,
                "朗读",
                onTts,
                selected = ttsActive,
                tint = if (hasTts) null else LocalArColors.current.textFaint,
                size = 34.dp,
            )
            ArIconButton(ArIcon.PanelLeft, "折叠左栏", onToggleLeft, selected = leftOpen, size = 34.dp)
            ArIconButton(
                ArIcon.Sparkle,
                "AI 右栏",
                onToggleChat,
                selected = chatOpen,
                tint = LocalArColors.current.ai,
                size = 34.dp,
            )
            ArIconButton(ArIcon.Sun, "切换主题", onCycleTheme, size = 34.dp)

            Box {
                ArIconButton(ArIcon.More, "更多", { menu = true }, size = 34.dp)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("搜索全文") },
                        onClick = { menu = false; onSearch() },
                    )
                    DropdownMenuItem(
                        text = { Text("标注列表") },
                        onClick = { menu = false; onAnnotations() },
                    )
                    DropdownMenuItem(
                        text = { Text("显示设置") },
                        onClick = { menu = false; onDisplay() },
                    )
                    DropdownMenuItem(
                        text = { Text("朗读播放器") },
                        onClick = { menu = false; onPlayer() },
                        enabled = hasTts,
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("矩形框选") },
                        onClick = { menu = false; onRect() },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopLayoutSwitch(layout: KiteDocLayout, onLayout: (KiteDocLayout) -> Unit) {
    Row(
        Modifier
            .height(30.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        DesktopLayoutOption(ArIcon.LayoutSingle, "单页", layout is KiteDocLayout.Paged) {
            onLayout(KiteDocLayout.Paged(Orientation.Horizontal))
        }
        DesktopLayoutOption(ArIcon.LayoutSpread, "双页对开", layout is KiteDocLayout.Spread) {
            onLayout(KiteDocLayout.Spread(Orientation.Horizontal))
        }
        DesktopLayoutOption(ArIcon.LayoutScroll, "连续滚动", layout is KiteDocLayout.Continuous) {
            onLayout(KiteDocLayout.Continuous(Orientation.Vertical))
        }
    }
}

@Composable
private fun DesktopLayoutOption(
    icon: ArIcon,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(26.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) colors.surface else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        ArIconGlyph(
            icon,
            Modifier.size(16.dp),
            if (selected) colors.onSurface else LocalArColors.current.textMuted,
            2.0f,
        )
    }
}

/** Left column of the desktop reader: TOC, search, annotations, display and read-aloud. */
@Composable
internal fun DesktopReaderLeftPanel(
    selected: ReaderPanel,
    hasTts: Boolean,
    onSelect: (ReaderPanel) -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .width(280.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tabs = buildList {
                add(ReaderPanel.Toc)
                add(ReaderPanel.Search)
                add(ReaderPanel.Annotations)
                add(ReaderPanel.Display)
                if (hasTts) add(ReaderPanel.Player)
            }
            for (panel in tabs) {
                DesktopLeftTab(
                    panel = panel,
                    selected = selected == panel,
                    onClick = { onSelect(panel) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        ArDivider()
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

@Composable
private fun DesktopLeftTab(
    panel: ReaderPanel,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val icon = when (panel) {
        ReaderPanel.Toc -> ArIcon.Toc
        ReaderPanel.Search -> ArIcon.Search
        ReaderPanel.Annotations -> ArIcon.Notes
        ReaderPanel.Display -> ArIcon.Type
        ReaderPanel.Player -> ArIcon.Headphones
        else -> ArIcon.Chat
    }
    Row(
        modifier
            .height(30.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        ArIconGlyph(
            icon,
            Modifier.size(14.dp),
            if (selected) colors.onPrimaryContainer else LocalArColors.current.textMuted,
            2.1f,
        )
        Text(
            panel.desktopLabel(),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) colors.onPrimaryContainer else LocalArColors.current.textMuted,
            maxLines = 1,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

private fun ReaderPanel.desktopLabel(): String = when (this) {
    ReaderPanel.Toc -> "目录"
    ReaderPanel.Search -> "搜索"
    ReaderPanel.Annotations -> "标注"
    ReaderPanel.Display -> "显示"
    ReaderPanel.Player -> "朗读"
    ReaderPanel.Chat -> "对话"
    ReaderPanel.None -> ""
}

/**
 * The desktop AI column. It has a compact header of its own so it reads as a peer to the left
 * inspector rather than as the tablet's generic docked panel.
 */
@Composable
internal fun DesktopChatHeader(onClose: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        ArIconGlyph(ArIcon.Sparkle, Modifier.size(16.dp), LocalArColors.current.ai)
        Text("AI 助手", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.weight(1f))
        ArIconButton(ArIcon.Close, "关闭 AI 右栏", onClose, size = 28.dp)
    }
}

/** A 1dp vertical rule; used between the three desktop reader columns. */
@Composable
internal fun DesktopColumnDivider() {
    Box(
        Modifier.width(1.dp).fillMaxHeight()
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
    )
}

