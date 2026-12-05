package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile
import io.github.yuroyami.kitepdf.core.render.ReaderImages
import io.github.yuroyami.kitepdf.epub.ReaderFontFamily
import io.github.yuroyami.kitepdf.core.render.ReaderTheme
import io.github.yuroyami.kitepdf.core.render.RgbColor

/** Reflow typeface; `null` keeps the publisher's fonts. */
enum class ReaderFontChoice(val id: String, val label: String, val family: ReaderFontFamily?) {
    Publisher("publisher", "原书", null),
    Serif("serif", "衬线", ReaderFontFamily.SERIF),
    Sans("sans", "无衬线", ReaderFontFamily.SANS_SERIF),
    Mono("mono", "等宽", ReaderFontFamily.MONOSPACE),
    ;

    companion object {
        fun fromId(id: String?): ReaderFontChoice =
            entries.firstOrNull { it.id == id?.lowercase() } ?: Publisher
    }
}

/** How the page is painted. Kept to the three choices the desktop app offers. */
enum class ReaderAppearanceTheme(val id: String, val label: String) {
    Light("light", "白纸"),
    Sepia("sepia", "护眼"),
    Dark("dark", "夜间"),
    ;

    /**
     * The theme handed to the viewer.
     *
     * Non-light themes ask for `ReaderImages.LineArt`, which also recolours line art. A scanned or
     * text-as-image page (and most fixed-layout PDFs) is one big image: without this, night mode
     * paints black glyphs on dark paper — the page is themed but unreadable.
     */
    val kite: ReaderTheme
        get() = when (this) {
            Light -> ReaderTheme.Light
            Sepia, Dark -> base.withImages(ReaderImages.LineArt)
        }

    private val base: ReaderTheme
        get() = when (this) {
            Light -> ReaderTheme.Light
            Sepia -> ReaderTheme.Sepia
            Dark -> ReaderTheme.Dark
        }

    companion object {
        fun fromId(id: String?): ReaderAppearanceTheme =
            entries.firstOrNull { it.id == id?.lowercase() } ?: Light
    }
}

/**
 * Reader typography: page theme plus the reflow font size.
 *
 * Reflowable books (EPUB) get a real font size, because `EpubSettings.fontSize` re-lays out the
 * text; fixed-layout PDFs ignore it (their text size is part of the page) and rely on zoom instead.
 */
data class ReaderAppearance(
    val theme: ReaderAppearanceTheme = ReaderAppearanceTheme.Light,
    /** 80 % … 180 %; only reflowable books change size with it. */
    val fontScale: Float = 1f,
    /** Multiplies every line's height; 1.0 is as authored. Reflow only. */
    val lineHeight: Float = 1.0f,
    /** Reflow typeface; ignored by fixed-layout PDFs. */
    val font: ReaderFontChoice = ReaderFontChoice.Publisher,
) {
    /** Point size handed to KitePDF; 12 pt is the library's own default. */
    val epubFontSize: Double get() = 12.0 * fontScale.coerceIn(0.75f, 2.0f)

    val isDark: Boolean get() = theme == ReaderAppearanceTheme.Dark
}

/**
 * The three page colours each theme paints with (page, behind the page, text), shared by the
 * Compose viewer and the EPUB reflow so a page never ends up half dark.
 */
object ReaderAppearanceColors {
    // Alpha is mandatory: `Color(0xFFFFFF)` is fully transparent, not white.
    fun pageBackground(theme: ReaderAppearanceTheme): Long = when (theme) {
        ReaderAppearanceTheme.Light -> 0xFFFFFFFF
        ReaderAppearanceTheme.Sepia -> 0xFFF4ECD8
        ReaderAppearanceTheme.Dark -> 0xFF111214
    }

    fun viewportBackground(theme: ReaderAppearanceTheme): Long = when (theme) {
        ReaderAppearanceTheme.Light -> 0xFFEBE8E2
        ReaderAppearanceTheme.Sepia -> 0xFFE3D8BE
        ReaderAppearanceTheme.Dark -> 0xFF000000
    }

    /** Only used for reflow, where KitePDF can recolour the text itself. */
    fun textColor(theme: ReaderAppearanceTheme): RgbColor? = when (theme) {
        ReaderAppearanceTheme.Light -> null // as authored
        ReaderAppearanceTheme.Sepia -> RgbColor(0.30, 0.26, 0.20)
        ReaderAppearanceTheme.Dark -> RgbColor(0.83, 0.84, 0.86)
    }
}

/** Stores the appearance in `settings.json`, stamped like every other setting. */
object ReaderAppearancePreference {

    private const val THEME_KEY = "readerTheme"
    private const val FONT_SCALE_KEY = "readerFontScale"
    private const val LINE_HEIGHT_KEY = "readerLineHeight"
    private const val FONT_KEY = "readerFontFamily"

    /** The four line heights the sheet offers; KitePDF wants a multiplier, not points. */
    val LINE_HEIGHTS: List<Float> = listOf(1.0f, 1.2f, 1.4f, 1.6f)

    const val MIN_SCALE: Float = 0.8f
    const val MAX_SCALE: Float = 1.8f
    const val STEP: Float = 0.1f

    fun read(settings: SettingsFile): ReaderAppearance {
        val values = settings.readValues()
        return ReaderAppearance(
            theme = ReaderAppearanceTheme.fromId(values[THEME_KEY]),
            fontScale = values[FONT_SCALE_KEY]?.toFloatOrNull()?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f,
            lineHeight = values[LINE_HEIGHT_KEY]?.toFloatOrNull()?.coerceIn(1.0f, 2.0f) ?: 1.0f,
            font = ReaderFontChoice.fromId(values[FONT_KEY]),
        )
    }

    fun write(settings: SettingsFile, appearance: ReaderAppearance) {
        val values = settings.readValues().toMutableMap()
        values[THEME_KEY] = appearance.theme.id
        values[FONT_SCALE_KEY] = (kotlin.math.round(appearance.fontScale.coerceIn(MIN_SCALE, MAX_SCALE) * 100) / 100).toString()
        values[LINE_HEIGHT_KEY] = (kotlin.math.round(appearance.lineHeight.coerceIn(1.0f, 2.0f) * 10) / 10).toString()
        values[FONT_KEY] = appearance.font.id
        settings.writeValuesChanging(values, HlcClock(values["syncDeviceId"] ?: "local"))
    }
}
