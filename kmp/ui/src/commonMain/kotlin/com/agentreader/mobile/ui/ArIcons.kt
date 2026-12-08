package com.agentreader.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The small line-icon set the prototype uses. Drawn locally so no icon dependency is needed. */
enum class ArIcon {
    Book,
    Notes,
    Chat,
    Settings,
    Search,
    Sort,
    More,
    Back,
    Close,
    Plus,
    ChevronDown,
    ChevronRight,
    Toc,
    Headphones,
    Type,
    Play,
    Pause,
    Previous,
    Next,
    Cloud,
    Check,
    Trash,
    Share,
    Rect,
    Quote,
    Stop,
    Restart,
    Bookmark,
    Info,
    Sparkle,
    Tool,
    LayoutSingle,
    LayoutSpread,
    LayoutScroll,
    ZoomIn,
    ZoomOut,
    PanelLeft,
    Sun,
    Folder,
    Grid,
    Rows,
}

@Composable
fun ArIconGlyph(
    icon: ArIcon,
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = LocalContentColor.current,
    strokeWidth: Float = 1.9f,
) {
    Canvas(modifier) { drawArIcon(icon, tint, strokeWidth) }
}

private fun DrawScope.drawArIcon(icon: ArIcon, color: Color, strokeWidth: Float) {
    val s = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    val stroke = Stroke(
        width = strokeWidth * s,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, p(x1, y1), p(x2, y2), stroke.width, StrokeCap.Round)
    fun circle(x: Float, y: Float, r: Float, fill: Boolean = false) =
        drawCircle(color, r * s, p(x, y), style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else stroke)
    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 0f) {
        if (r > 0f) {
            drawRoundRect(
                color,
                p(x, y),
                Size(w * s, h * s),
                androidx.compose.ui.geometry.CornerRadius(r * s),
                style = Stroke(stroke.width, cap = StrokeCap.Round),
            )
        } else {
            drawRect(color, p(x, y), Size(w * s, h * s), style = Stroke(stroke.width))
        }
    }

    when (icon) {
        ArIcon.Grid -> {
            rect(3.5f, 3.5f, 7f, 7f, 1.6f)
            rect(13.5f, 3.5f, 7f, 7f, 1.6f)
            rect(3.5f, 13.5f, 7f, 7f, 1.6f)
            rect(13.5f, 13.5f, 7f, 7f, 1.6f)
        }

        ArIcon.Rows -> {
            line(4f, 6.5f, 20f, 6.5f)
            line(4f, 12f, 20f, 12f)
            line(4f, 17.5f, 20f, 17.5f)
        }

        ArIcon.Folder -> {
            val folder = Path().apply {
                moveTo(3f * s, 8f * s)
                lineTo(3f * s, 18.4f * s)
                cubicTo(3f * s, 19.2f * s, 3.5f * s, 19.8f * s, 4.4f * s, 19.8f * s)
                lineTo(19.6f * s, 19.8f * s)
                cubicTo(20.5f * s, 19.8f * s, 21f * s, 19.2f * s, 21f * s, 18.4f * s)
                lineTo(21f * s, 8.6f * s)
                cubicTo(21f * s, 7.8f * s, 20.5f * s, 7.2f * s, 19.6f * s, 7.2f * s)
                lineTo(11.4f * s, 7.2f * s)
                lineTo(9.8f * s, 5.4f * s)
                lineTo(4.4f * s, 5.4f * s)
                cubicTo(3.5f * s, 5.4f * s, 3f * s, 6f * s, 3f * s, 6.8f * s)
                close()
            }
            drawPath(folder, color, style = stroke)
        }

        ArIcon.Book -> {
            val left = Path().apply {
                moveTo(3f * s, 5.5f * s)
                cubicTo(6f * s, 4.4f * s, 9.4f * s, 5.3f * s, 12f * s, 7.6f * s)
                lineTo(12f * s, 20.2f * s)
                cubicTo(9.4f * s, 18.2f * s, 6f * s, 17.4f * s, 3f * s, 18.2f * s)
                close()
            }
            val right = Path().apply {
                moveTo(21f * s, 5.5f * s)
                cubicTo(18f * s, 4.4f * s, 14.6f * s, 5.3f * s, 12f * s, 7.6f * s)
                lineTo(12f * s, 20.2f * s)
                cubicTo(14.6f * s, 18.2f * s, 18f * s, 17.4f * s, 21f * s, 18.2f * s)
                close()
            }
            drawPath(left, color, style = stroke)
            drawPath(right, color, style = stroke)
        }

        ArIcon.Notes -> {
            val path = Path().apply {
                moveTo(6f * s, 15.5f * s)
                lineTo(14.5f * s, 7f * s)
                lineTo(18f * s, 10.5f * s)
                lineTo(9.5f * s, 19f * s)
                lineTo(5f * s, 20f * s)
                close()
            }
            drawPath(path, color, style = stroke)
            line(13f, 18f, 20f, 18f)
        }

        ArIcon.Chat -> {
            val star = Path().apply {
                moveTo(12f * s, 2.5f * s)
                lineTo(14.2f * s, 9.2f * s)
                lineTo(21f * s, 12f * s)
                lineTo(14.2f * s, 14.8f * s)
                lineTo(12f * s, 21.5f * s)
                lineTo(9.8f * s, 14.8f * s)
                lineTo(3f * s, 12f * s)
                lineTo(9.8f * s, 9.2f * s)
                close()
            }
            drawPath(star, color, style = stroke)
            circle(19f, 5f, 1.2f, fill = true)
        }

        ArIcon.Settings -> {
            line(4f, 7f, 20f, 7f)
            line(4f, 12f, 20f, 12f)
            line(4f, 17f, 20f, 17f)
            circle(9f, 7f, 2f, fill = true)
            circle(16f, 12f, 2f, fill = true)
            circle(7f, 17f, 2f, fill = true)
        }

        ArIcon.Search -> {
            circle(10.5f, 10.5f, 6.3f)
            line(15.4f, 15.4f, 20f, 20f)
        }

        ArIcon.Sort -> {
            line(4f, 7f, 16f, 7f)
            line(4f, 12f, 12f, 12f)
            line(4f, 17f, 8f, 17f)
            line(19f, 7f, 19f, 18f)
            line(16f, 15f, 19f, 18f)
            line(22f, 15f, 19f, 18f)
        }

        ArIcon.More -> {
            circle(5f, 12f, 1.5f, fill = true)
            circle(12f, 12f, 1.5f, fill = true)
            circle(19f, 12f, 1.5f, fill = true)
        }

        ArIcon.Back -> {
            line(15f, 5f, 8f, 12f)
            line(8f, 12f, 15f, 19f)
        }

        ArIcon.Close -> {
            line(6f, 6f, 18f, 18f)
            line(18f, 6f, 6f, 18f)
        }

        ArIcon.Plus -> {
            line(12f, 4f, 12f, 20f)
            line(4f, 12f, 20f, 12f)
        }

        ArIcon.ChevronDown -> {
            line(6f, 9f, 12f, 15f)
            line(12f, 15f, 18f, 9f)
        }

        ArIcon.ChevronRight -> {
            line(9f, 6f, 15f, 12f)
            line(15f, 12f, 9f, 18f)
        }

        ArIcon.Toc -> {
            line(9f, 6f, 20f, 6f)
            line(9f, 12f, 20f, 12f)
            line(9f, 18f, 20f, 18f)
            circle(4.6f, 6f, 1.2f, fill = true)
            circle(4.6f, 12f, 1.2f, fill = true)
            circle(4.6f, 18f, 1.2f, fill = true)
        }

        ArIcon.Headphones -> {
            val arc = Path().apply {
                moveTo(4f * s, 14f * s)
                cubicTo(4f * s, 4.5f * s, 20f * s, 4.5f * s, 20f * s, 14f * s)
            }
            drawPath(arc, color, style = stroke)
            drawRoundRect(
                color,
                p(2.8f, 13f),
                Size(4f * s, 7.2f * s),
                androidx.compose.ui.geometry.CornerRadius(2f * s),
                style = stroke,
            )
            drawRoundRect(
                color,
                p(17.2f, 13f),
                Size(4f * s, 7.2f * s),
                androidx.compose.ui.geometry.CornerRadius(2f * s),
                style = stroke,
            )
        }

        ArIcon.Type -> {
            line(4.5f, 20f, 11.5f, 4f)
            line(11.5f, 4f, 18.5f, 20f)
            line(7.8f, 14f, 15.2f, 14f)
        }

        ArIcon.Play -> {
            val path = Path().apply {
                moveTo(8f * s, 4.8f * s)
                lineTo(19f * s, 12f * s)
                lineTo(8f * s, 19.2f * s)
                close()
            }
            drawPath(path, color)
        }

        ArIcon.Pause -> {
            drawRoundRect(color, p(6.5f, 5f), Size(3.6f * s, 14f * s), androidx.compose.ui.geometry.CornerRadius(1f * s))
            drawRoundRect(color, p(13.9f, 5f), Size(3.6f * s, 14f * s), androidx.compose.ui.geometry.CornerRadius(1f * s))
        }

        ArIcon.Previous -> {
            line(6f, 5f, 6f, 19f)
            val path = Path().apply {
                moveTo(18f * s, 5f * s)
                lineTo(8f * s, 12f * s)
                lineTo(18f * s, 19f * s)
                close()
            }
            drawPath(path, color)
        }

        ArIcon.Next -> {
            line(18f, 5f, 18f, 19f)
            val path = Path().apply {
                moveTo(6f * s, 5f * s)
                lineTo(16f * s, 12f * s)
                lineTo(6f * s, 19f * s)
                close()
            }
            drawPath(path, color)
        }

        ArIcon.Cloud -> {
            val path = Path().apply {
                moveTo(7f * s, 18f * s)
                cubicTo(3.6f * s, 18f * s, 2.7f * s, 12.8f * s, 6.1f * s, 11.6f * s)
                cubicTo(5.8f * s, 6.5f * s, 12.8f * s, 4.7f * s, 15f * s, 9.4f * s)
                cubicTo(18.8f * s, 8.6f * s, 21.5f * s, 11.8f * s, 20f * s, 14.6f * s)
                cubicTo(22f * s, 15.9f * s, 20.9f * s, 18f * s, 18.5f * s, 18f * s)
                close()
            }
            drawPath(path, color, style = stroke)
        }

        ArIcon.Check -> {
            line(5f, 12f, 10f, 17f)
            line(10f, 17f, 19f, 7f)
        }

        // A wrench: the work log's tool steps, next to the sparkle used for thinking.
        ArIcon.Tool -> {
            circle(8f, 16f, 3.2f)
            line(10.4f, 13.6f, 17.4f, 6.6f)
            line(15.6f, 4.8f, 19.2f, 8.4f)
            line(19.2f, 4.8f, 15.6f, 8.4f)
        }

        ArIcon.Trash -> {
            line(4f, 7f, 20f, 7f)
            line(9f, 7f, 9.5f, 4.5f)
            line(14.5f, 4.5f, 15f, 7f)
            val path = Path().apply {
                moveTo(6.5f * s, 7f * s)
                lineTo(7.6f * s, 20f * s)
                lineTo(16.4f * s, 20f * s)
                lineTo(17.5f * s, 7f * s)
            }
            drawPath(path, color, style = stroke)
            line(10f, 11f, 10.4f, 17f)
            line(14f, 11f, 13.6f, 17f)
        }

        ArIcon.Share -> {
            circle(6f, 12f, 2.4f)
            circle(18f, 6f, 2.4f)
            circle(18f, 18f, 2.4f)
            line(8.2f, 10.9f, 15.8f, 7.1f)
            line(8.2f, 13.1f, 15.8f, 16.9f)
        }

        ArIcon.Rect -> {
            drawRoundRect(
                color,
                p(3.5f, 6f),
                Size(17f * s, 12f * s),
                androidx.compose.ui.geometry.CornerRadius(2f * s),
                style = stroke,
            )
        }

        ArIcon.Quote -> {
            val left = Path().apply {
                moveTo(5f * s, 8f * s)
                lineTo(10f * s, 8f * s)
                lineTo(10f * s, 13f * s)
                cubicTo(10f * s, 16.5f * s, 7.5f * s, 18f * s, 5f * s, 18.5f * s)
                lineTo(5f * s, 15.5f * s)
                cubicTo(6.5f * s, 15f * s, 7f * s, 14f * s, 7f * s, 13f * s)
                lineTo(5f * s, 13f * s)
                close()
            }
            val right = Path().apply {
                moveTo(14f * s, 8f * s)
                lineTo(19f * s, 8f * s)
                lineTo(19f * s, 13f * s)
                cubicTo(19f * s, 16.5f * s, 16.5f * s, 18f * s, 14f * s, 18.5f * s)
                lineTo(14f * s, 15.5f * s)
                cubicTo(15.5f * s, 15f * s, 16f * s, 14f * s, 16f * s, 13f * s)
                lineTo(14f * s, 13f * s)
                close()
            }
            drawPath(left, color)
            drawPath(right, color)
        }

        ArIcon.Stop -> {
            drawRoundRect(color, p(7f, 7f), Size(10f * s, 10f * s), androidx.compose.ui.geometry.CornerRadius(1.5f * s))
        }

        ArIcon.Restart -> {
            drawArc(
                color,
                startAngle = 35f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = p(4f, 4f),
                size = Size(16f * s, 16f * s),
                style = stroke,
            )
            line(12f, 2.5f, 12f, 6.5f)
            line(9.5f, 5f, 12f, 7.5f)
        }

        ArIcon.Bookmark -> {
            val path = Path().apply {
                moveTo(7f * s, 4f * s)
                lineTo(17f * s, 4f * s)
                lineTo(17f * s, 20f * s)
                lineTo(12f * s, 16f * s)
                lineTo(7f * s, 20f * s)
                close()
            }
            drawPath(path, color, style = stroke)
        }

        ArIcon.Info -> {
            circle(12f, 12f, 8f)
            line(12f, 11f, 12f, 16f)
            circle(12f, 8f, 0.9f, fill = true)
        }

        ArIcon.Sparkle -> {
            val path = Path().apply {
                moveTo(12f * s, 3f * s)
                lineTo(13.8f * s, 10.2f * s)
                lineTo(21f * s, 12f * s)
                lineTo(13.8f * s, 13.8f * s)
                lineTo(12f * s, 21f * s)
                lineTo(10.2f * s, 13.8f * s)
                lineTo(3f * s, 12f * s)
                lineTo(10.2f * s, 10.2f * s)
                close()
            }
            drawPath(path, color, style = stroke)
        }

        ArIcon.LayoutSingle -> {
            rect(5f, 4f, 14f, 16f, 1.5f)
            line(7.5f, 8f, 16.5f, 8f)
            line(7.5f, 11f, 16.5f, 11f)
            line(7.5f, 14f, 14f, 14f)
        }

        ArIcon.LayoutSpread -> {
            rect(3f, 5f, 8f, 14f, 1f)
            rect(13f, 5f, 8f, 14f, 1f)
        }

        ArIcon.LayoutScroll -> {
            rect(6f, 3.5f, 12f, 17f, 1.5f)
            line(9f, 8f, 15f, 8f)
            line(9f, 11f, 15f, 11f)
            line(9f, 14f, 13f, 14f)
        }

        ArIcon.ZoomIn -> {
            circle(10.5f, 10.5f, 6.2f)
            line(15f, 15f, 20f, 20f)
            line(7.5f, 10.5f, 13.5f, 10.5f)
            line(10.5f, 7.5f, 10.5f, 13.5f)
        }

        ArIcon.ZoomOut -> {
            circle(10.5f, 10.5f, 6.2f)
            line(15f, 15f, 20f, 20f)
            line(7.5f, 10.5f, 13.5f, 10.5f)
        }

        ArIcon.PanelLeft -> {
            rect(3.5f, 4.5f, 17f, 15f, 1.5f)
            line(9.5f, 4.5f, 9.5f, 19.5f)
        }

        ArIcon.Sun -> {
            circle(12f, 12f, 4f)
            for (angle in 0 until 360 step 45) {
                val radians = angle * kotlin.math.PI / 180.0
                val dx = kotlin.math.cos(radians).toFloat()
                val dy = kotlin.math.sin(radians).toFloat()
                line(12f + dx * 6.4f, 12f + dy * 6.4f, 12f + dx * 8.6f, 12f + dy * 8.6f)
            }
        }
    }
}

/** A 40dp circular icon button; 44dp on touch layouts, as the design tokens require. */
@Composable
fun ArIconButton(
    icon: ArIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    tint: Color? = null,
    size: Dp = if (LocalArWidth.current == ArWidth.Phone) 44.dp else 40.dp,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = tint ?: if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        ArIconGlyph(icon, Modifier.size(22.dp), fg)
    }
}
