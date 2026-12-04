package com.agentreader.mobile.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.tts.ReadAloudState
import com.agentreader.mobile.tts.ReadAloudStatus

/**
 * The read-aloud bar, shown at the bottom of the page while speaking or paused.
 *
 * It shows the sentence currently being spoken, which is how the user knows where the voice is —
 * platform voices report no timestamps, so the sentence itself is the position indicator.
 */
@Composable
fun ReadAloudBar(
    status: ReadAloudStatus,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onPreviousSentence: (() -> Unit)? = null,
    onNextSentence: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (status.state) {
                        ReadAloudState.Speaking -> "朗读中 ${status.index + 1}/${status.total}"
                        ReadAloudState.Paused -> "已暂停 ${status.index + 1}/${status.total}"
                        ReadAloudState.Idle -> "朗读"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                if (status.error != null) {
                    TextButton(onClick = onStop) { Text("关闭") }
                } else {
                    if (onPreviousSentence != null) {
                        TextButton(onClick = onPreviousSentence) { Text("上一句") }
                    }
                    if (status.state == ReadAloudState.Paused) {
                        TextButton(onClick = onResume) { Text("继续") }
                    } else {
                        TextButton(onClick = onPause) { Text("暂停") }
                    }
                    if (onNextSentence != null) {
                        TextButton(onClick = onNextSentence) { Text("下一句") }
                    }
                    TextButton(onClick = onRestart) { Text("重头") }
                    TextButton(onClick = onStop) { Text("停止") }
                }
            }
            Text(
                text = status.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            status.error?.let { message ->
                Text(
                    message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * 显示: page theme and reflow font size.
 *
 * Theme applies to every document (the page is painted in the theme's colours); the font size only
 * moves reflowable books, because a PDF's type size is part of the page — zoom is the equivalent
 * there, and the sheet says so instead of offering a control that would do nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DisplaySheet(
    appearance: ReaderAppearance,
    isReflowable: Boolean,
    onChange: (ReaderAppearance) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("页面", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (theme in ReaderAppearanceTheme.entries) {
                    val selected = appearance.theme == theme
                    Surface(
                        color = Color(ReaderAppearanceColors.pageBackground(theme)),
                        contentColor = if (theme == ReaderAppearanceTheme.Dark) Color(0xFFD6D6D6) else Color(0xFF202020),
                        shape = MaterialTheme.shapes.small,
                        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier.clickable { onChange(appearance.copy(theme = theme)) },
                    ) {
                        Text(
                            theme.label,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text("字号", style = MaterialTheme.typography.titleSmall)
            if (isReflowable) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            val next = (appearance.fontScale - ReaderAppearancePreference.STEP)
                                .coerceAtLeast(ReaderAppearancePreference.MIN_SCALE)
                            onChange(appearance.copy(fontScale = next))
                        },
                    ) { Text("A-") }
                    Text("${(appearance.fontScale * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = {
                            val next = (appearance.fontScale + ReaderAppearancePreference.STEP)
                                .coerceAtMost(ReaderAppearancePreference.MAX_SCALE)
                            onChange(appearance.copy(fontScale = next))
                        },
                    ) { Text("A+") }
                    TextButton(onClick = { onChange(appearance.copy(fontScale = 1f)) }) { Text("默认") }
                }
                Text(
                    "字号改变会重新排版，并回到原来的位置。",
                    style = MaterialTheme.typography.bodySmall,
                )

                Text("字体", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (choice in ReaderFontChoice.entries) {
                        val selected = appearance.font == choice
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable { onChange(appearance.copy(font = choice)) },
                        ) {
                            Text(
                                choice.label,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                Text("行距", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (value in ReaderAppearancePreference.LINE_HEIGHTS) {
                        val selected = kotlin.math.abs(appearance.lineHeight - value) < 0.01f
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.clickable { onChange(appearance.copy(lineHeight = value)) },
                        ) {
                            Text(
                                "${value}×",
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            } else {
                Text(
                    "PDF 的字号是页面的一部分，改不了；用 ⋮ 里的「放大 / 缩小」缩放页面。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
