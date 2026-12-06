package com.agentreader.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentreader.mobile.engine.DocMeta

enum class ArButtonTone { Primary, Outline, Ghost, Danger, Ai }
enum class ArButtonSize { Small, Medium }

@Composable
fun ArButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: ArButtonTone = ArButtonTone.Primary,
    size: ArButtonSize = ArButtonSize.Medium,
    icon: ArIcon? = null,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val ar = LocalArColors.current
    val background = when (tone) {
        ArButtonTone.Primary -> colors.primary
        ArButtonTone.Outline -> Color.Transparent
        ArButtonTone.Ghost -> Color.Transparent
        ArButtonTone.Danger -> ar.dangerContainer
        ArButtonTone.Ai -> ar.aiContainer
    }
    val content = when (tone) {
        ArButtonTone.Primary -> colors.onPrimary
        ArButtonTone.Outline -> colors.onSurface
        ArButtonTone.Ghost -> colors.onSurfaceVariant
        ArButtonTone.Danger -> ar.danger
        ArButtonTone.Ai -> ar.ai
    }
    val height = if (size == ArButtonSize.Small) 34.dp else 44.dp
    val horizontal = if (size == ArButtonSize.Small) 10.dp else 16.dp
    Row(
        modifier
            .height(height)
            .clip(MaterialTheme.shapes.small)
            .background(background)
            .then(
                if (tone == ArButtonTone.Outline) {
                    Modifier.border(1.dp, colors.outline, MaterialTheme.shapes.small)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = horizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) ArIconGlyph(icon, Modifier.size(16.dp), content, 2.1f)
        Text(
            text,
            color = content,
            style = if (size == ArButtonSize.Small) {
                MaterialTheme.typography.labelMedium
            } else {
                MaterialTheme.typography.labelLarge
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A compact pill used for filters and option lists. */
@Composable
fun ArChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    icon: ArIcon? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(if (selected) colors.primaryContainer else colors.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            ArIconGlyph(
                icon,
                Modifier.size(13.dp),
                if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                2.1f,
            )
        }
        Text(
            if (count != null) "$text $count" else text,
            color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun ArSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    /** Applied to the inner text field, for hosts that want to focus it on open (⌘K). */
    textFieldModifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier
            .height(40.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (focused) colors.surface else colors.surfaceVariant)
            .border(
                1.dp,
                if (focused) colors.primary else Color.Transparent,
                MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ArIconGlyph(ArIcon.Search, Modifier.size(17.dp), LocalArColors.current.textMuted)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().then(textFieldModifier),
            )
        }
        if (value.isNotEmpty()) {
            ArIconButton(
                ArIcon.Close,
                "清空",
                onClick = { onValueChange("") },
                size = 28.dp,
                tint = LocalArColors.current.textMuted,
            )
        }
    }
}

@Composable
fun ArSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (count != null) {
            Text(
                " $count",
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
            )
        }
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

/** One settings destination: icon tile, title, optional summary, chevron. */
@Composable
fun ArSettingRow(
    icon: ArIcon,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    iconTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(MaterialTheme.shapes.small)
                .background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            ArIconGlyph(icon, Modifier.size(19.dp), iconTint ?: colors.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (value != null) {
            Text(
                value,
                style = MaterialTheme.typography.bodySmall,
                color = LocalArColors.current.textMuted,
                maxLines = 1,
            )
        }
        if (trailing != null) {
            trailing()
        } else {
            ArIconGlyph(ArIcon.ChevronRight, Modifier.size(16.dp), LocalArColors.current.textFaint)
        }
    }
}

/**
 * The prototype's generated cover: a deterministic two-colour gradient with the title on it.
 * Used while a real cover renders, and permanently for cloud-only books.
 */
@Composable
fun BookCover(
    meta: DocMeta,
    bitmap: ImageBitmap?,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
) {
    val title = meta.displayTitle().ifBlank { meta.title }
    val hash = title.fold(0) { acc, ch -> (acc * 31 + ch.code) and 0x7FFFFFFF }
    val palettes = listOf(
        Color(0xFF0F4C4A) to Color(0xFF0E7C6B),
        Color(0xFF3B3F52) to Color(0xFF6B7089),
        Color(0xFF5B3A2E) to Color(0xFFA66B4F),
        Color(0xFF2F4858) to Color(0xFF4E8098),
        Color(0xFF4A3B63) to Color(0xFF8067A8),
        Color(0xFF5A4A1F) to Color(0xFFB08A35),
    )
    val pair = palettes[hash % palettes.size]
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(pair.first, pair.second))),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawCircle(
                    color = Color.White.copy(alpha = 0.10f),
                    radius = w * 0.42f,
                    center = Offset(w * 0.86f, h * 0.18f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.07f),
                    radius = w * 0.30f,
                    center = Offset(w * 0.14f, h * 0.82f),
                )
                repeat(4) { index ->
                    val y = h * (0.58f + index * 0.055f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.10f),
                        start = Offset(w * 0.14f, y),
                        end = Offset(w * 0.86f, y),
                        strokeWidth = w * 0.012f,
                    )
                }
            }
            Text(
                title.take(1).ifEmpty { "书" },
                modifier = Modifier.align(Alignment.Center),
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
            )
            if (showTitle) {
                Text(
                    title,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ArEmptyState(
    icon: ArIcon,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            ArIconGlyph(icon, Modifier.size(26.dp), LocalArColors.current.textMuted, 1.7f)
        }
        Text(
            title,
            modifier = Modifier.padding(top = 14.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            body,
            modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = LocalArColors.current.textMuted,
        )
        action?.invoke()
    }
}

/** The header shared by the app's list screens. */
@Composable
fun ArPageHead(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (LocalArWidth.current == ArWidth.Phone) {
                    MaterialTheme.typography.headlineSmall
                } else {
                    MaterialTheme.typography.headlineLarge
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalArColors.current.textMuted,
                    maxLines = 1,
                )
            }
        }
        actions()
    }
}

fun DocMeta.progressFraction(): Float {
    if (unit == "chapter") {
        val chapter = chapter ?: 0
        return if (chapter <= 0) 0f else (chapter / (chapter + 6f)).coerceIn(0.02f, 0.98f)
    }
    val page = lastPage ?: 0
    val total = numPages ?: 0
    return if (page <= 0 || total <= 0) 0f else (page.toFloat() / total).coerceIn(0f, 1f)
}

fun DocMeta.isFinished(): Boolean {
    if (unit == "chapter") return false
    val page = lastPage ?: 0
    val total = numPages ?: 0
    return total > 0 && page >= total
}

fun DocMeta.lastReadLabel(): String {
    val updated = positionUpdatedAt ?: return "未开始"
    val now = com.agentreader.mobile.engine.currentTimeMillis()
    val delta = (now - updated).coerceAtLeast(0L)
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

@Composable
fun ArProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    track: Color = MaterialTheme.colorScheme.surfaceVariant,
    height: Dp = 3.dp,
) {
    Box(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(0.dp)
                .background(Color.Transparent),
        )
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                color = color,
                size = androidx.compose.ui.geometry.Size(size.width * fraction.coerceIn(0f, 1f), size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
            )
        }
    }
}

@Composable
fun ArLabelValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = LocalArColors.current.textMuted)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun ArDivider(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
    )
}

@Composable
fun ArCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val base = modifier
        .clip(MaterialTheme.shapes.large)
        .background(MaterialTheme.colorScheme.surface)
        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
    Box(if (onClick != null) base.clickable(onClick = onClick) else base) {
        content()
    }
}

/** Keeps text buttons vertically centred without Material's 48dp minimum getting in the way. */
@Composable
fun ArInlineAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
    )
}

/** A neutral text field label style for the forms in settings. */
val ArFormTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(color = LocalContentColor.current)

@Composable
fun ArIconBadge(icon: ArIcon, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        ArIconGlyph(icon, Modifier.size(12.dp), tint, 2.4f)
    }
}

@Composable
fun ArSpacer(height: Dp) = Spacer(Modifier.height(height))

@Composable
fun ArRowSpacer(width: Dp) = Spacer(Modifier.width(width))
