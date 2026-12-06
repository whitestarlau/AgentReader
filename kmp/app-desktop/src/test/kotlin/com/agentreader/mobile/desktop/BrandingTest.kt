package com.agentreader.mobile.desktop

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import javax.imageio.ImageIO

/**
 * The desktop icon is generated (`tools/make-icons.py`), not hand-kept, and jpackage only bakes the
 * bundle .icns in. Two things can silently go wrong: the PNG never reaches the classpath, or it
 * reaches it as a broken file. Both used to end in "the Dock shows the Java coffee cup", so they are
 * asserted rather than eyeballed.
 */
class BrandingTest {

    @Test
    fun theWindowIconIsOnTheClasspath() {
        val stream = javaClass.getResourceAsStream("/icon.png")
        assertNotNull(stream, "src/main/resources/icon.png 没有进 classpath")
        stream.use { stream ->
            val image = ImageIO.read(stream)
            assertNotNull(image, "icon.png 不是能解码的 PNG")
            assertTrue(image.width >= 128 && image.height >= 128, "图标太小：${image.width}×${image.height}")
            assertTrue(image.width == image.height, "图标必须是正方形：${image.width}×${image.height}")
        }
    }
}
