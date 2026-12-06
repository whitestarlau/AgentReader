package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The AI panel: transcript, streaming text and one input row. It is a plain column so the same
 * content can sit in a phone bottom sheet or a docked tablet sidebar — it never replaces the book.
 */
@Composable
fun ChatPanel(
    controller: ChatController?,
    initialDraft: String? = null,
    onDraftConsumed: () -> Unit = {},
    onExport: ((ChatController.ExportedFile) -> Unit)? = null,
    modifier: Modifier = Modifier,
    contextLabel: String? = null,
    /** Shown next to configuration errors ("去填 API Key"); hosts without a settings page pass null. */
    onOpenSettings: (() -> Unit)? = null,
) {
    if (controller == null) {
        ArEmptyState(
            icon = ArIcon.Chat,
            title = "还没有配置 AI 接口",
            body = "在「设置 → AI 对话」里填写接口地址、模型与 API Key；配置后会在这里流式回答。",
            modifier = modifier,
        )
        return
    }

    var draft by remember { mutableStateOf("") }
    LaunchedEffect(initialDraft) {
        if (!initialDraft.isNullOrBlank()) {
            draft = "【引用原文】\n" + initialDraft + "\n\n"
            onDraftConsumed()
        }
    }
    var conversationMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    /** Set by 新建对话: a fresh conversation should have its caret already in the input. */
    var focusInput by remember { mutableStateOf(false) }
    val inputFocus = remember { FocusRequester() }
    LaunchedEffect(focusInput, controller.active?.id) {
        if (focusInput) {
            runCatching { inputFocus.requestFocus() }
            focusInput = false
        }
    }
    val listState = rememberLazyListState()
    val totalItems = controller.messages.size + if (controller.streaming) 1 else 0

    LaunchedEffect(totalItems, controller.streamedText) {
        if (totalItems > 0) listState.scrollToItem(totalItems - 1)
    }

    Column(modifier.fillMaxSize()) {
        // Switching conversations lives in the title pill; creating one is a labelled button, because
        // "新建对话" inside a menu that only opens when you click the conversation's name is an entry
        // point nobody finds (which is exactly what happened).
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        controller.active?.title?.ifEmpty { "对话" } ?: "对话",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ArIconGlyph(ArIcon.ChevronDown, Modifier.size(12.dp), LocalArColors.current.textMuted)
                }
                // The whole pill opens the conversation list; the Box above is only visual.
                Box(
                    Modifier
                        .matchParentSize()
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { conversationMenu = true },
                )
                DropdownMenu(
                    expanded = conversationMenu,
                    onDismissRequest = { conversationMenu = false },
                    modifier = Modifier.widthIn(min = 220.dp, max = 300.dp),
                ) {
                    // 新建 sits at the top of the list: the list is where people look for it.
                    DropdownMenuItem(
                        text = { Text("新建对话") },
                        leadingIcon = {
                            ArIconGlyph(ArIcon.Plus, Modifier.size(16.dp), LocalArColors.current.ai, 2.2f)
                        },
                        onClick = {
                            conversationMenu = false
                            controller.newConversation()
                            focusInput = true
                        },
                    )
                    HorizontalDivider()
                    for (conversation in controller.conversations) {
                        val current = conversation.id == controller.active?.id
                        DropdownMenuItem(
                            text = {
                                Text(
                                    conversation.title.ifEmpty { "对话" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            leadingIcon = if (current) {
                                {
                                    ArIconGlyph(
                                        ArIcon.Check,
                                        Modifier.size(16.dp),
                                        MaterialTheme.colorScheme.primary,
                                        2.2f,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                conversationMenu = false
                                controller.select(conversation)
                            },
                        )
                    }
                }
            }
            ArButton(
                text = "新建对话",
                onClick = {
                    controller.newConversation()
                    focusInput = true
                },
                tone = ArButtonTone.Ai,
                size = ArButtonSize.Small,
                icon = ArIcon.Plus,
            )
            ArIconButton(ArIcon.More, "对话操作", { moreMenu = true }, size = 34.dp)
            Box {
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("重命名对话") },
                        onClick = {
                            moreMenu = false
                            renameDraft = controller.active?.title.orEmpty()
                            renameOpen = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("删除对话") },
                        onClick = {
                            moreMenu = false
                            controller.deleteActive()
                        },
                    )
                    HorizontalDivider()
                    for (format in com.agentreader.mobile.ai.ChatExportFormat.entries) {
                        DropdownMenuItem(
                            text = { Text("导出 ${format.name}") },
                            onClick = {
                                moreMenu = false
                                controller.export(format)?.let { file -> onExport?.invoke(file) }
                            },
                        )
                    }
                }
            }
        }

        if (controller.messages.isEmpty() && !controller.streaming) {
            ChatEmpty(
                title = "边看边问",
                suggestions = listOf(
                    "总结这一章",
                    "解释当前页的一个概念",
                    "列出作者的三个主要论点",
                ),
                onSuggestion = { draft = it },
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(controller.messages) { message -> MessageBubble(message) }
                if (controller.streaming) {
                    item { StreamingBubble(controller.streamedText, controller.streamedTools.toList()) }
                }
            }
        }

        controller.error?.let { message ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    message,
                    color = LocalArColors.current.danger,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                // A message the user cannot act on is a dead end: jump straight to the field.
                if (onOpenSettings != null && controller.needsAiSetup) {
                    ArInlineAction("去设置", onOpenSettings, color = LocalArColors.current.danger)
                }
            }
        }

        val mentionMatch = Regex("@([^@\\s]{0,24})$").find(draft)
        if (mentionMatch != null) {
            val items = controller.mentionItems(mentionMatch.groupValues[1])
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (item in items) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(LocalArColors.current.aiContainer)
                            .clickable {
                                draft = draft.replaceRange(mentionMatch.range, item.token + " ")
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    ) {
                        Text(item.label, style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.ai)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ArContextPill(ArIcon.Book, contextLabel ?: "本书")
                ArContextPill(ArIcon.Chat, "引用与标注可用 @")
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Surface(
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.large,
                ) {
                    Box(Modifier.heightIn(min = 40.dp, max = 110.dp).padding(horizontal = 13.dp, vertical = 10.dp)) {
                        if (draft.isEmpty()) {
                            Text(
                                "问这本书…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalArColors.current.textMuted,
                            )
                        }
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth().focusRequester(inputFocus),
                        )
                    }
                }
                val canSend = draft.isNotBlank() && !controller.streaming
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                controller.streaming -> LocalArColors.current.danger
                                canSend -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable {
                            if (controller.streaming) {
                                controller.stop()
                            } else if (draft.isNotBlank()) {
                                controller.send(draft)
                                draft = ""
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    ArIconGlyph(
                        if (controller.streaming) ArIcon.Stop else ArIcon.Play,
                        Modifier.size(18.dp),
                        when {
                            controller.streaming -> androidx.compose.ui.graphics.Color.White
                            canSend -> MaterialTheme.colorScheme.onPrimary
                            else -> LocalArColors.current.textFaint
                        },
                        2.2f,
                    )
                }
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("重命名对话") },
            text = { OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    controller.renameActive(renameDraft)
                    renameOpen = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ArContextPill(icon: ArIcon, text: String) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ArIconGlyph(icon, Modifier.size(11.dp), LocalArColors.current.textMuted, 2.4f)
        Text(text, style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textMuted, maxLines = 1)
    }
}

@Composable
private fun ChatEmpty(title: String, suggestions: List<String>, onSuggestion: (String) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArIconGlyph(ArIcon.Sparkle, Modifier.size(18.dp), LocalArColors.current.ai)
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "回答会引用这本书的正文、目录和标注；点正文选中文字也能直接引用。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            for (suggestion in suggestions) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onSuggestion(suggestion) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(suggestion, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: UiMessage) {
    val isUser = message.role == "user"
    if (isUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(0.88f),
            ) {
                Column(Modifier.padding(11.dp)) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ArIconGlyph(ArIcon.Sparkle, Modifier.size(13.dp), LocalArColors.current.ai, 2.1f)
                Text("AI", style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.ai)
            }
            MarkdownText(message.text)
            if (message.tools.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    for (tool in message.tools) {
                        ToolChip(tool, running = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(text: String, tools: List<String>) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ArIconGlyph(ArIcon.Sparkle, Modifier.size(13.dp), LocalArColors.current.ai, 2.1f)
            Text("AI", style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.ai)
        }
        if (text.isBlank()) {
            Text("…", style = MaterialTheme.typography.bodyMedium, color = LocalArColors.current.textMuted)
        } else {
            MarkdownText(text)
        }
        for (tool in tools) ToolChip(tool, running = tool.startsWith("调用"))
    }
}

@Composable
private fun ToolChip(text: String, running: Boolean) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (running) LocalArColors.current.aiContainer else MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        ArIconGlyph(
            if (running) ArIcon.Sparkle else ArIcon.Check,
            Modifier.size(11.dp),
            if (running) LocalArColors.current.ai else LocalArColors.current.textMuted,
            2.4f,
        )
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (running) LocalArColors.current.ai else LocalArColors.current.textMuted,
            maxLines = 1,
        )
    }
}
