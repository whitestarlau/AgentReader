package com.agentreader.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The chat panel: transcript, streaming text and one input row. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    controller: ChatController?,
    onBack: () -> Unit,
    initialDraft: String? = null,
    onDraftConsumed: () -> Unit = {},
    onExport: ((ChatController.ExportedFile) -> Unit)? = null,
) {
    if (controller == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("AI 对话") },
                    navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text("还没有配置 AI 接口：在设置里填写 baseUrl、模型与 API Key 后再来。")
            }
        }
        return
    }

    var draft by remember { mutableStateOf("") }
    LaunchedEffect(initialDraft) {
        if (!initialDraft.isNullOrBlank()) {
            draft = "【引用原文】\n" + initialDraft + "\n\n"
            onDraftConsumed()
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val totalItems = controller.messages.size + if (controller.streaming) 1 else 0

    LaunchedEffect(totalItems, controller.streamedText) {
        if (totalItems > 0) listState.scrollToItem(totalItems - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        controller.active?.title?.ifEmpty { "AI 对话" } ?: "AI 对话",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("返回") } },
                actions = {
                    Box {
                        TextButton(onClick = { menuOpen = true }) { Text("会话") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            for (conversation in controller.conversations) {
                                DropdownMenuItem(
                                    text = { Text(conversation.title.ifEmpty { "对话" }) },
                                    onClick = {
                                        menuOpen = false
                                        controller.select(conversation)
                                    },
                                )
                            }
                        }
                    }
                    Box {
                        TextButton(onClick = { exportOpen = true }) { Text("⋮") }
                        DropdownMenu(expanded = exportOpen, onDismissRequest = { exportOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("新建对话") },
                                onClick = {
                                    exportOpen = false
                                    controller.newConversation()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("重命名对话") },
                                onClick = {
                                    exportOpen = false
                                    renameDraft = controller.active?.title.orEmpty()
                                    renameOpen = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("删除对话") },
                                onClick = {
                                    exportOpen = false
                                    controller.deleteActive()
                                },
                            )
                            HorizontalDivider()
                            for (format in com.agentreader.mobile.ai.ChatExportFormat.values()) {
                                DropdownMenuItem(
                                    text = { Text("导出 ${format.name}") },
                                    onClick = {
                                        exportOpen = false
                                        controller.export(format)?.let { file -> onExport?.invoke(file) }
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(controller.messages) { message -> MessageBubble(message) }
                if (controller.streaming) {
                    item { StreamingBubble(controller.streamedText, controller.streamedTools.toList()) }
                }
            }
            controller.error?.let { message ->
                Text(
                    message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            val mentionMatch = Regex("@([^@\\s]{0,24})$").find(draft)
            if (mentionMatch != null) {
                val items = controller.mentionItems(mentionMatch.groupValues[1])
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (item in items) {
                        TextButton(onClick = {
                            draft = draft.replaceRange(mentionMatch.range, item.token + " ")
                        }) { Text(item.label) }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("问这本书…") },
                    maxLines = 4,
                )
                if (controller.streaming) {
                    Button(onClick = { controller.stop() }) { Text("停止") }
                } else {
                    Button(
                        onClick = {
                            controller.send(draft)
                            draft = ""
                        },
                        enabled = draft.isNotBlank(),
                    ) { Text("发送") }
                }
            }
        }
    }

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("重命名对话") },
            text = {
                OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it }, singleLine = true)
            },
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
private fun MessageBubble(message: UiMessage) {
    val isUser = message.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column(Modifier.padding(10.dp)) {
                if (isUser) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                } else {
                    MarkdownText(message.text)
                }
                for (tool in message.tools) {
                    Text("· $tool", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun StreamingBubble(text: String, tools: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(0.92f),
        ) {
            Column(Modifier.padding(10.dp)) {
                MarkdownText(text.ifEmpty { "…" })
                for (tool in tools) Text("· $tool", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
