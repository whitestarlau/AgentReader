package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One row in the ⌘K palette: a label, an optional hint on the right, and what it does. */
data class CommandEntry(
    val group: String,
    val label: String,
    val icon: ArIcon,
    val detail: String? = null,
    /** Shortcut or state shown greyed on the right, e.g. "⌘I" or "PDF". */
    val hint: String? = null,
    val run: () -> Unit,
)

/**
 * The prototype's ⌘K palette: type a few letters, land on a book or a command, press Enter.
 *
 * It exists because the desktop window has more actions than a toolbar can hold, and because
 * "open the third book" should not require finding the shelf first. Arrow keys move the cursor,
 * Enter runs, Esc closes — the same keys every other macOS palette uses.
 */
@Composable
fun CommandPalette(
    entries: List<CommandEntry>,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var cursor by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }

    val matches = remember(query, entries) {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) {
            entries
        } else {
            entries.filter { entry ->
                entry.label.lowercase().contains(needle) ||
                    entry.detail?.lowercase()?.contains(needle) == true
            }
        }
    }
    LaunchedEffect(matches.size) { if (cursor > matches.lastIndex) cursor = 0 }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
            // A click outside the card closes it, like every macOS sheet.
            .clickable(onClick = onDismiss)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    when (event.key) {
                        Key.Escape -> { onDismiss(); true }
                        Key.DirectionDown -> {
                            if (matches.isNotEmpty()) cursor = (cursor + 1).coerceAtMost(matches.lastIndex)
                            true
                        }
                        Key.DirectionUp -> {
                            if (matches.isNotEmpty()) cursor = (cursor - 1).coerceAtLeast(0)
                            true
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            matches.getOrNull(cursor)?.run()
                            onDismiss()
                            true
                        }
                        else -> false
                    }
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .padding(top = 96.dp)
                .widthIn(max = 580.dp)
                .fillMaxWidth(0.92f)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                // Swallow clicks inside the card so they do not reach the dismiss layer.
                .clickable(enabled = false, onClick = {})
                .padding(vertical = 8.dp),
        ) {
            ArSearchField(
                value = query,
                onValueChange = {
                    query = it
                    cursor = 0
                },
                placeholder = "搜索书或命令…",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                textFieldModifier = Modifier.focusRequester(focus),
            )
            ArDivider()

            if (matches.isEmpty()) {
                Text(
                    "没有匹配的书或命令",
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                )
            } else {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                ) {
                    var lastGroup: String? = null
                    matches.forEachIndexed { index, entry ->
                        if (entry.group != lastGroup) {
                            Text(
                                entry.group,
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalArColors.current.textFaint,
                                modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 3.dp),
                            )
                            lastGroup = entry.group
                        }
                        CommandRow(
                            entry = entry,
                            selected = index == cursor,
                            onClick = {
                                entry.run()
                                onDismiss()
                            },
                        )
                    }
                }
            }
            ArDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("↑↓ 选择", style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textFaint)
                Text("↵ 执行", style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textFaint)
                Text("esc 关闭", style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textFaint)
            }
        }
    }
}

@Composable
private fun CommandRow(
    entry: CommandEntry,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) colors.primaryContainer else colors.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ArIconGlyph(
            entry.icon,
            Modifier.size(16.dp),
            if (selected) colors.onPrimaryContainer else LocalArColors.current.textMuted,
        )
        Column(Modifier.weight(1f)) {
            Text(
                entry.label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            )
            entry.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        entry.hint?.takeIf { it.isNotBlank() }?.let { hint ->
            Text(hint, style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textFaint)
        }
    }
}

/**
 * Everything the palette can do on the shelf. Books come first in the list order because opening a
 * book is what a reader actually wants ⌘K for; the commands are the fallback.
 */
internal fun paletteEntries(
    state: ReaderAppState,
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    onPickFile: () -> Unit,
    onTheme: () -> Unit,
    themeLabel: String,
): List<CommandEntry> = buildList {
    add(CommandEntry("命令", "导入文档", ArIcon.Plus, hint = "⌘I", run = onPickFile))
    add(
        CommandEntry(
            "命令",
            "打开设置",
            ArIcon.Settings,
            hint = "⌘,",
            run = {
                state.backToShelf()
                onTab(AppTab.Settings)
            },
        ),
    )
    add(
        CommandEntry(
            "命令",
            "回到书架",
            ArIcon.Book,
            detail = if (tab == AppTab.Shelf && state.opened == null) "当前" else null,
            run = {
                state.backToShelf()
                onTab(AppTab.Shelf)
            },
        ),
    )
    add(
        CommandEntry("命令", "标注", ArIcon.Notes, run = {
            state.backToShelf()
            onTab(AppTab.Notes)
        }),
    )
    add(
        CommandEntry("命令", "对话", ArIcon.Chat, run = {
            state.backToShelf()
            onTab(AppTab.Chats)
        }),
    )
    add(CommandEntry("命令", "切换主题", ArIcon.Sun, detail = "当前：$themeLabel", run = onTheme))
    for (doc in state.docs) {
        add(
            CommandEntry(
                group = "书籍",
                label = doc.displayTitle(),
                icon = ArIcon.Book,
                detail = listOfNotNull(doc.ext?.uppercase(), doc.lastReadLabel()).joinToString(" · "),
                run = { state.open(doc.id) },
            ),
        )
    }
}
