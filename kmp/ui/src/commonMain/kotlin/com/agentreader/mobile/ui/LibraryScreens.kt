package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.ai.ConversationMeta
import com.agentreader.mobile.ai.ConversationStore
import com.agentreader.mobile.engine.Annotation
import com.agentreader.mobile.engine.DocMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class LibraryNote(
    val doc: DocMeta,
    val annotation: Annotation,
)

/**
 * Library-wide annotations. The engine stores annotations per document, so this tab walks the
 * shelf and joins them with the book titles — no new file format, and everything syncs as before.
 */
@Composable
fun NotesScreen(
    state: ReaderAppState,
    onOpenBook: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val notes by produceState(initialValue = emptyList<LibraryNote>(), state.docs) {
        value = withContext(Dispatchers.Default) {
            state.docs.flatMap { meta ->
                runCatching { state.engine.library.annotations(meta.id) }
                    .getOrDefault(emptyList())
                    .map { LibraryNote(meta, it) }
            }.sortedWith(
                compareByDescending<LibraryNote> { it.annotation.updatedAt ?: 0L }
                    .thenByDescending { it.annotation.page },
            )
        }
    }

    Column(modifier.fillMaxSize()) {
        ArPageHead(
            title = "标注",
            subtitle = "全部书里的 ${notes.size} 条标注",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (notes.isEmpty()) {
            ArEmptyState(
                icon = ArIcon.Notes,
                title = "还没有标注",
                body = "在书里选中文字或拖出矩形，标注会汇总到这里。",
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(notes, key = { it.doc.id + "/" + it.annotation.id }) { note ->
                    val accent = parseHexColor(note.annotation.color) ?: MaterialTheme.colorScheme.primary
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenBook(note.doc.id, note.annotation.id) }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .padding(top = 3.dp)
                                .size(3.dp, 40.dp)
                                .background(accent, MaterialTheme.shapes.extraSmall),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                note.annotation.text?.takeIf { it.isNotBlank() } ?: "（矩形框选）",
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    note.doc.displayTitle(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    note.annotation.chapter?.let { "第 ${it + 1} 章" }
                                        ?: "第 ${note.annotation.page} 页",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LocalArColors.current.textMuted,
                                )
                            }
                        }
                        ArIconGlyph(
                            ArIcon.ChevronRight,
                            Modifier.size(15.dp),
                            LocalArColors.current.textFaint,
                        )
                    }
                    ArDivider()
                }
            }
        }
    }
}

private data class LibraryChat(
    val doc: DocMeta,
    val conversation: ConversationMeta,
)

/** Library-wide conversations, one row per book/conversation, newest first. */
@Composable
fun ChatsScreen(
    state: ReaderAppState,
    onOpenBook: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val store = remember(state.engine.library) { ConversationStore(state.engine.library) }
    val chats by produceState(initialValue = emptyList<LibraryChat>(), state.docs) {
        value = withContext(Dispatchers.Default) {
            state.docs.flatMap { meta ->
                // Opening a book creates a default conversation eagerly; only list the ones that
                // actually have a message in them.
                store.list(meta.id)
                    .filter { it.updatedAt > it.createdAt }
                    .map { LibraryChat(meta, it) }
            }.sortedByDescending { it.conversation.updatedAt }
        }
    }

    Column(modifier.fillMaxSize()) {
        ArPageHead(
            title = "对话",
            subtitle = "和书聊过的 ${chats.size} 段对话",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (chats.isEmpty()) {
            ArEmptyState(
                icon = ArIcon.Chat,
                title = "还没有对话",
                body = "打开一本书，点底部的「对话」就能边读边问；对话栏右上角的「新建对话」可以另起一段。",
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(chats, key = { it.doc.id + "/" + it.conversation.id }) { chat ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenBook(chat.doc.id, chat.conversation.id) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(LocalArColors.current.aiContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            ArIconGlyph(ArIcon.Chat, Modifier.size(19.dp), LocalArColors.current.ai)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                chat.conversation.title.ifBlank { "对话" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                chat.doc.displayTitle(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalArColors.current.textMuted,
                            )
                        }
                        Text(
                            relativeTime(chat.conversation.updatedAt),
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalArColors.current.textMuted,
                        )
                        ArIconGlyph(
                            ArIcon.ChevronRight,
                            Modifier.size(15.dp),
                            LocalArColors.current.textFaint,
                        )
                    }
                    ArDivider()
                }
            }
        }
    }
}

private fun relativeTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val delta = (com.agentreader.mobile.engine.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        delta < minute -> "刚刚"
        delta < hour -> "${delta / minute} 分钟前"
        delta < day -> "${delta / hour} 小时前"
        delta < 30 * day -> "${delta / day} 天前"
        else -> "很久以前"
    }
}

