package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.SettingsFile
import io.github.yuroyami.kitepdf.core.render.ReaderImages
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Theme and font size are ordinary settings: they must round-trip, clamp, and carry a sync stamp. */
class ReaderAppearanceTest {

    private val root: File = Files.createTempDirectory("ar-appearance").toFile()

    private fun settings(): SettingsFile =
        SettingsFile(File(root, "settings.json").path, File(root, "settings-stamps.json").path)

    @AfterTest
    fun cleanup() {
        root.deleteRecursively()
    }

    @Test
    fun defaultsToWhitePaperAtNormalSize() {
        val look = ReaderAppearancePreference.read(settings())
        assertEquals(ReaderAppearanceTheme.Light, look.theme)
        assertEquals(1f, look.fontScale)
        assertEquals(12.0, look.epubFontSize, "KitePDF's own default body size")
    }

    @Test
    fun themeAndFontSizeRoundTrip() {
        val file = settings()
        ReaderAppearancePreference.write(file, ReaderAppearance(ReaderAppearanceTheme.Sepia, 1.3f))

        val look = ReaderAppearancePreference.read(file)
        assertEquals(ReaderAppearanceTheme.Sepia, look.theme)
        assertEquals(1.3f, look.fontScale)
        assertEquals(15.6, look.epubFontSize, 0.001)
    }

    @Test
    fun fontScaleIsClampedAndKeepsTwoDigits() {
        val file = settings()
        ReaderAppearancePreference.write(file, ReaderAppearance(ReaderAppearanceTheme.Light, 9f))
        assertEquals(ReaderAppearancePreference.MAX_SCALE, ReaderAppearancePreference.read(file).fontScale)

        ReaderAppearancePreference.write(file, ReaderAppearance(ReaderAppearanceTheme.Light, 0.01f))
        assertEquals(ReaderAppearancePreference.MIN_SCALE, ReaderAppearancePreference.read(file).fontScale)

        // One decimal at a time: 1.15 must not turn into 1.1500001 in settings.json.
        ReaderAppearancePreference.write(file, ReaderAppearance(ReaderAppearanceTheme.Light, 1.15f))
        assertEquals("1.15", file.readValues()["readerFontScale"])
    }

    @Test
    fun unknownThemeFallsBackToLight() {
        val file = settings()
        val values = file.readValues().toMutableMap()
        values["readerTheme"] = "purple"
        file.writeValues(values)
        assertEquals(ReaderAppearanceTheme.Light, ReaderAppearancePreference.read(file).theme)
    }

    @Test
    fun settingsAreStampedForSync() {
        val file = settings()
        ReaderAppearancePreference.write(file, ReaderAppearance(ReaderAppearanceTheme.Dark, 1.2f))
        val stamps = file.readStamps()
        assertTrue(stamps.containsKey("readerTheme"), stamps.toString())
        assertTrue(stamps.containsKey("readerFontScale"), stamps.toString())
    }

    @Test
    fun everyThemeHasOpaquePageAndViewportColours() {
        for (theme in ReaderAppearanceTheme.entries) {
            val page = ReaderAppearanceColors.pageBackground(theme)
            val viewport = ReaderAppearanceColors.viewportBackground(theme)
            // `Color(0xFFFFFF)` would be fully transparent — the alpha byte must be set.
            assertEquals(0xFF, (page shr 24) and 0xFF, "$theme page alpha")
            assertEquals(0xFF, (viewport shr 24) and 0xFF, "$theme viewport alpha")
        }
        assertNull(ReaderAppearanceColors.textColor(ReaderAppearanceTheme.Light), "white paper keeps authored colours")
        assertTrue(ReaderAppearanceColors.textColor(ReaderAppearanceTheme.Dark) != null)
    }

    @Test
    fun nonLightThemesAlsoRecolourLineArt() {
        // A scanned page is one big image: without LineArt, night mode paints black glyphs on dark paper.
        assertEquals(ReaderImages.Unchanged, ReaderAppearanceTheme.Light.kite.images)
        assertEquals(ReaderImages.LineArt, ReaderAppearanceTheme.Dark.kite.images)
        assertEquals(ReaderImages.LineArt, ReaderAppearanceTheme.Sepia.kite.images)
    }

    @Test
    fun lineHeightRoundTripsAndClamps() {
        val file = settings()
        assertEquals(1.0f, ReaderAppearancePreference.read(file).lineHeight)

        ReaderAppearancePreference.write(file, ReaderAppearance(lineHeight = 1.4f))
        assertEquals(1.4f, ReaderAppearancePreference.read(file).lineHeight)
        assertEquals("1.4", file.readValues()["readerLineHeight"])

        ReaderAppearancePreference.write(file, ReaderAppearance(lineHeight = 9f))
        assertEquals(2.0f, ReaderAppearancePreference.read(file).lineHeight)
        assertTrue(ReaderAppearancePreference.LINE_HEIGHTS.contains(1.0f))
    }

    @Test
    fun fontChoiceRoundTripsAndKeepsPublisherByDefault() {
        val file = settings()
        assertEquals(ReaderFontChoice.Publisher, ReaderAppearancePreference.read(file).font)
        assertNull(ReaderFontChoice.Publisher.family, "publisher fonts = let the book decide")

        ReaderAppearancePreference.write(file, ReaderAppearance(font = ReaderFontChoice.Sans))
        assertEquals(ReaderFontChoice.Sans, ReaderAppearancePreference.read(file).font)
        assertEquals("sans", file.readValues()["readerFontFamily"])

        val values = file.readValues().toMutableMap()
        values["readerFontFamily"] = "comic"
        file.writeValues(values)
        assertEquals(ReaderFontChoice.Publisher, ReaderAppearancePreference.read(file).font)
    }

    @Test
    fun darkThemeIsTheOnlyDarkOne() {
        assertTrue(ReaderAppearance(ReaderAppearanceTheme.Dark, 1f).isDark)
        assertTrue(!ReaderAppearance(ReaderAppearanceTheme.Sepia, 1f).isDark)
    }
}
