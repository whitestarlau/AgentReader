package com.agentreader.mobile.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.tts.ReadAloudState
import com.agentreader.mobile.tts.ReadAloudStatus
import kotlin.math.abs

/**
 * Size of the compact bar, and of the margin around it.
 *
 * The bar floats over the page, so the reader lays the book out into the area above it: these two
 * numbers are the reservation (`bar + margin × 2`) the page has to keep free at the bottom. Keeping
 * the height fixed is what lets the reservation be exact instead of measured-then-corrected.
 */
internal val ReadAloudBarHeight = 44.dp
internal val ReadAloudBarMargin = 4.dp

/**
 * The compact read-aloud bar: the sentence, previous/pause/next. Tapping it opens the full player,
 * where speed and engine policy live. This keeps five text buttons off a phone's bottom edge.
 */
@Composable
fun ReadAloudMini(
    status: ReadAloudStatus,
    onOpen: () -> Unit,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val speaking = status.state == ReadAloudState.Speaking
    val transition = rememberInfiniteTransition(label = "tts-wave")
    val bar1 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(720, delayMillis = 0), RepeatMode.Reverse),
        label = "wave-1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(720, delayMillis = 150), RepeatMode.Reverse),
        label = "wave-2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(720, delayMillis = 300), RepeatMode.Reverse),
        label = "wave-3",
    )

    Row(
        modifier
            .fillMaxWidth()
            // A fixed height: the reader reserves exactly this much at the bottom of the page, and
            // a bar that grew with a long sentence would eat into the text it was meant to spare.
            .height(ReadAloudBarHeight)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.size(width = 14.dp, height = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            val heights = if (speaking) listOf(bar1, bar2, bar3) else listOf(0.4f, 0.4f, 0.4f)
            for (height in heights) {
                Box(
                    Modifier
                        .size(width = 3.dp, height = (4 + height * 10).dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                when (status.state) {
                    ReadAloudState.Speaking -> "朗读中 · ${status.index + 1}/${status.total}"
                    ReadAloudState.Paused -> "已暂停 · ${status.index + 1}/${status.total}"
                    ReadAloudState.Idle -> "朗读"
                },
                style = MaterialTheme.typography.labelSmall,
                color = LocalArColors.current.textMuted,
                maxLines = 1,
            )
            Text(
                status.text.ifBlank { status.error ?: "准备朗读" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        ArIconButton(ArIcon.Previous, "上一句", onPrevious, size = 32.dp)
        ArIconButton(
            if (speaking) ArIcon.Pause else ArIcon.Play,
            if (speaking) "暂停" else "继续",
            onToggle,
            size = 32.dp,
        )
        ArIconButton(ArIcon.Next, "下一句", onNext, size = 32.dp)
    }
}

/** The full player: sentence, progress, transport and speed. */
@Composable
fun ReadAloudPlayer(
    status: ReadAloudStatus,
    title: String,
    rate: Float,
    onRateChange: (Float) -> Unit,
    onRestart: () -> Unit,
    onPrevious: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val speaking = status.state == ReadAloudState.Speaking
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(LocalArColors.current.aiContainer),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.Headphones, Modifier.size(24.dp), LocalArColors.current.ai)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (status.state) {
                        ReadAloudState.Speaking -> "正在朗读"
                        ReadAloudState.Paused -> "已暂停"
                        ReadAloudState.Idle -> if (status.error != null) "朗读失败" else "准备朗读"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                )
            }
            ArIconButton(ArIcon.Stop, "停止朗读", onStop, tint = LocalArColors.current.danger)
        }

        Box(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(14.dp),
        ) {
            Text(
                status.text.ifBlank { status.error ?: "点播放，从这一页的第一句开始。" },
                style = MaterialTheme.typography.bodyLarge,
                color = if (status.error != null) LocalArColors.current.danger else MaterialTheme.colorScheme.onSurface,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val fraction = if (status.total > 0) (status.index + 1f) / status.total else 0f
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(
                    if (status.total > 0) "第 ${status.index + 1} / ${status.total} 句" else "尚未开始",
                    style = MaterialTheme.typography.labelSmall,
                    color = LocalArColors.current.textMuted,
                )
                Box(Modifier.weight(1f))
                if (status.error != null) {
                    Text(
                        status.error.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = LocalArColors.current.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArIconButton(ArIcon.Restart, "重头朗读", onRestart, size = 46.dp)
            ArIconButton(ArIcon.Previous, "上一句", onPrevious, size = 46.dp)
            Box(
                Modifier
                    .padding(horizontal = 10.dp)
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(
                    if (speaking) ArIcon.Pause else ArIcon.Play,
                    Modifier.size(26.dp),
                    MaterialTheme.colorScheme.onPrimary,
                    1.4f,
                )
            }
            ArIconButton(ArIcon.Next, "下一句", onNext, size = 46.dp)
            ArIconButton(ArIcon.Stop, "停止", onStop, size = 46.dp)
        }

        ArDivider()
        Text("语速", style = MaterialTheme.typography.titleSmall)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (value in listOf(0.7f, 0.85f, 1.0f, 1.15f, 1.3f, 1.6f, 2.0f)) {
                ArChip("${value}×", abs(rate - value) < 0.01f, { onRateChange(value) })
            }
        }
        Text(
            "朗读按句推进，翻页后自动接着读；引擎策略在「设置 → 朗读」里。",
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
    }
}
