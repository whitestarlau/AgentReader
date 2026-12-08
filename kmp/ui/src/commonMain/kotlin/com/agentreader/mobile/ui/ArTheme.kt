package com.agentreader.mobile.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's visual tokens, lifted from `design/css/tokens.css`.
 *
 * The prototype's key decision is that the *shell* follows the reading theme: a white page never
 * sits under a dark top bar. [AgentReaderTheme] therefore takes a [ReaderAppearanceTheme] and
 * returns the matching Material 3 colour scheme instead of one hard-coded dark scheme.
 */
@Immutable
data class ArColors(
    val ai: Color,
    val aiContainer: Color,
    val onAi: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val info: Color,
    val infoContainer: Color,
    val textMuted: Color,
    val textFaint: Color,
    val borderStrong: Color,
    val page: Color,
    val viewport: Color,
    val isDark: Boolean,
)

private val LightArColors = ArColors(
    ai = Color(0xFF5B5BD6),
    aiContainer = Color(0xFFE6E6FB),
    onAi = Color(0xFFFFFFFF),
    success = Color(0xFF2E9E6B),
    successContainer = Color(0xFFDFF3E9),
    warning = Color(0xFFB97A10),
    warningContainer = Color(0xFFFBEED4),
    danger = Color(0xFFD5453B),
    dangerContainer = Color(0xFFFBE3E0),
    info = Color(0xFF2F7FD1),
    infoContainer = Color(0xFFE0EEFA),
    textMuted = Color(0xFF8A857C),
    textFaint = Color(0xFFB4AFA5),
    borderStrong = Color(0xFFCFC9BD),
    page = Color(0xFFFFFFFF),
    viewport = Color(0xFFEBE8E2),
    isDark = false,
)

private val SepiaArColors = ArColors(
    ai = Color(0xFF4F4FC4),
    aiContainer = Color(0xFFE2E0EF),
    onAi = Color(0xFFFFFFFF),
    success = Color(0xFF2E8A5C),
    successContainer = Color(0xFFD9E8CF),
    warning = Color(0xFFA56C0C),
    warningContainer = Color(0xFFF0DFBA),
    danger = Color(0xFFC2432F),
    dangerContainer = Color(0xFFF2D8CC),
    info = Color(0xFF2C6FB8),
    infoContainer = Color(0xFFD9E3EA),
    textMuted = Color(0xFF96886C),
    textFaint = Color(0xFFB9AB8D),
    borderStrong = Color(0xFFC8B995),
    page = Color(0xFFF4ECD8),
    viewport = Color(0xFFE3D8BE),
    isDark = false,
)

private val DarkArColors = ArColors(
    ai = Color(0xFF8B8BF5),
    aiContainer = Color(0xFF1F2040),
    onAi = Color(0xFF0D0E22),
    success = Color(0xFF4CC38A),
    successContainer = Color(0xFF12301F),
    warning = Color(0xFFE3A93B),
    warningContainer = Color(0xFF33270F),
    danger = Color(0xFFF06A60),
    dangerContainer = Color(0xFF3A1714),
    info = Color(0xFF5AA6F0),
    infoContainer = Color(0xFF122638),
    textMuted = Color(0xFF77746E),
    textFaint = Color(0xFF55524D),
    borderStrong = Color(0xFF3D4148),
    page = Color(0xFF111214),
    viewport = Color(0xFF000000),
    isDark = true,
)

val LocalArColors = staticCompositionLocalOf { LightArColors }

private fun lightScheme() = lightColorScheme(
    primary = Color(0xFF0E7C6B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCF0EB),
    onPrimaryContainer = Color(0xFF0B6B5C),
    secondary = Color(0xFF5B5BD6),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE6E6FB),
    onSecondaryContainer = Color(0xFF3C3C94),
    background = Color(0xFFF7F5F1),
    onBackground = Color(0xFF1C1B19),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1C1B19),
    surfaceVariant = Color(0xFFF1EEE9),
    onSurfaceVariant = Color(0xFF57534C),
    outline = Color(0xFFE4E0D8),
    outlineVariant = Color(0xFFF1EEE9),
    error = Color(0xFFD5453B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBE3E0),
    onErrorContainer = Color(0xFF7A1F18),
    scrim = Color(0xB81C1B19),
)

private fun sepiaScheme() = lightColorScheme(
    primary = Color(0xFF0B6B5C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8E6D2),
    onPrimaryContainer = Color(0xFF08574B),
    secondary = Color(0xFF4F4FC4),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E0EF),
    onSecondaryContainer = Color(0xFF35358F),
    background = Color(0xFFEFE6D2),
    onBackground = Color(0xFF3A3124),
    surface = Color(0xFFF6EEDD),
    onSurface = Color(0xFF3A3124),
    surfaceVariant = Color(0xFFE9DEC7),
    onSurfaceVariant = Color(0xFF6B5E47),
    outline = Color(0xFFDCCFB3),
    outlineVariant = Color(0xFFE9DEC7),
    error = Color(0xFFC2432F),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF2D8CC),
    onErrorContainer = Color(0xFF6B2016),
    scrim = Color(0xC03A3124),
)

private fun darkScheme() = darkColorScheme(
    primary = Color(0xFF4FD1BE),
    onPrimary = Color(0xFF06231F),
    primaryContainer = Color(0xFF123A35),
    onPrimaryContainer = Color(0xFF7BE3D3),
    secondary = Color(0xFF8B8BF5),
    onSecondary = Color(0xFF0D0E22),
    secondaryContainer = Color(0xFF1F2040),
    onSecondaryContainer = Color(0xFFC4C4FF),
    background = Color(0xFF101113),
    onBackground = Color(0xFFE8E6E2),
    surface = Color(0xFF18191C),
    onSurface = Color(0xFFE8E6E2),
    surfaceVariant = Color(0xFF202226),
    onSurfaceVariant = Color(0xFFA9A69F),
    outline = Color(0xFF2C2F35),
    outlineVariant = Color(0xFF202226),
    error = Color(0xFFF06A60),
    onError = Color(0xFF2A0906),
    errorContainer = Color(0xFF3A1714),
    onErrorContainer = Color(0xFFFFD9D5),
    scrim = Color(0xCC000000),
)

private val ArTypography = Typography(
    displayLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    displayMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    displaySmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

private val ArShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
)

/** Phone < 600dp, tablet 600–999dp, desktop ≥ 1000dp — the prototype's two breakpoints. */
enum class ArWidth { Phone, Tablet, Desktop }

/**
 * How a host picks one of the three layouts.
 *
 * The prototype ships phone and tablet as **one** width-responsive document and desktop as a
 * separate window, so a window width alone does not say which layout to draw: a narrow macOS
 * window is still a mouse-and-keyboard window, and a 1024dp iPad is still a tablet. Each host
 * therefore declares its own policy instead of letting the breakpoints decide for it.
 *
 *  - [Mobile] — Android and iOS: phone under 600dp, tablet above. Never the desktop shell.
 *  - [Desktop] — the Compose Desktop host: always the desktop shell, whatever the window size.
 *  - [Width] — the breakpoints over all three classes; for screenshots and tests.
 *  - [Fixed] — one class regardless of the window; for screenshots of a named device.
 */
sealed interface ArDevicePolicy {
    data object Mobile : ArDevicePolicy
    data object Desktop : ArDevicePolicy
    data object Width : ArDevicePolicy
    data class Fixed(val layout: ArWidth) : ArDevicePolicy
}

/** The layout [this] policy picks for a window [windowWidth] wide. */
fun ArDevicePolicy.resolve(windowWidth: Dp): ArWidth = when (this) {
    ArDevicePolicy.Mobile -> if (windowWidth < 600.dp) ArWidth.Phone else ArWidth.Tablet
    ArDevicePolicy.Desktop -> ArWidth.Desktop
    ArDevicePolicy.Width -> when {
        windowWidth < 600.dp -> ArWidth.Phone
        windowWidth < 1000.dp -> ArWidth.Tablet
        else -> ArWidth.Desktop
    }
    is ArDevicePolicy.Fixed -> layout
}

val LocalArWidth = staticCompositionLocalOf { ArWidth.Phone }

/**
 * The window width in dp. [LocalArWidth] only says which shell to draw; the desktop shell still
 * wants to know how much room it actually has (a 1000dp window cannot hold three columns).
 */
val LocalArWindowWidth = staticCompositionLocalOf { 1280.dp }

@Composable
fun AgentReaderTheme(
    theme: ReaderAppearanceTheme,
    content: @Composable () -> Unit,
) {
    val scheme = when (theme) {
        ReaderAppearanceTheme.Light -> lightScheme()
        ReaderAppearanceTheme.Sepia -> sepiaScheme()
        ReaderAppearanceTheme.Dark -> darkScheme()
    }
    val colors = when (theme) {
        ReaderAppearanceTheme.Light -> LightArColors
        ReaderAppearanceTheme.Sepia -> SepiaArColors
        ReaderAppearanceTheme.Dark -> DarkArColors
    }
    // The app draws behind the system bars, so their icons have to follow the theme they sit on.
    ArSystemBarStyle(dark = colors.isDark)
    CompositionLocalProvider(LocalArColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = ArTypography, shapes = ArShapes, content = content)
    }
}

/** Provides [LocalArWidth] and [LocalArWindowWidth] by applying [policy] to the window width. */
@Composable
fun ArWindowSize(
    policy: ArDevicePolicy = ArDevicePolicy.Mobile,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val windowWidth = maxWidth
        val width = policy.resolve(windowWidth)
        CompositionLocalProvider(
            LocalArWidth provides width,
            LocalArWindowWidth provides windowWidth,
            content = content,
        )
    }
}
