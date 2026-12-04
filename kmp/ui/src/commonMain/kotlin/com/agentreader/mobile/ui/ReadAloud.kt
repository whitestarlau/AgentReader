package com.agentreader.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
