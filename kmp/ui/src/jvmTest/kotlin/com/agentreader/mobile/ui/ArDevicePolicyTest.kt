package com.agentreader.mobile.ui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The prototype ships phone + tablet as one width-responsive document and desktop as its own
 * window. These tests pin that split: a narrow macOS window must stay a desktop window, and a wide
 * iPad must stay a tablet.
 */
class ArDevicePolicyTest {

    @Test
    fun mobileHostsSwitchAtSixHundredAndNeverReachTheDesktopShell() {
        assertEquals(ArWidth.Phone, ArDevicePolicy.Mobile.resolve(390.dp))
        assertEquals(ArWidth.Phone, ArDevicePolicy.Mobile.resolve(599.dp))
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Mobile.resolve(600.dp))
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Mobile.resolve(820.dp))
        // A 12.9" iPad Pro is 1024dp wide — still a tablet, not a desktop window.
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Mobile.resolve(1024.dp))
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Mobile.resolve(1440.dp))
    }

    @Test
    fun theDesktopHostAlwaysDrawsTheDesktopShell() {
        for (width in listOf(320, 600, 999, 1000, 1280, 2560)) {
            assertEquals(ArWidth.Desktop, ArDevicePolicy.Desktop.resolve(width.dp), "at ${width}dp")
        }
    }

    @Test
    fun widthPolicyAppliesBothBreakpoints() {
        assertEquals(ArWidth.Phone, ArDevicePolicy.Width.resolve(390.dp))
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Width.resolve(600.dp))
        assertEquals(ArWidth.Tablet, ArDevicePolicy.Width.resolve(999.dp))
        assertEquals(ArWidth.Desktop, ArDevicePolicy.Width.resolve(1000.dp))
        assertEquals(ArWidth.Desktop, ArDevicePolicy.Width.resolve(1280.dp))
    }

    @Test
    fun fixedPolicyIgnoresTheWindowSoScreenshotsAreReproducible() {
        for (layout in ArWidth.entries) {
            assertEquals(layout, ArDevicePolicy.Fixed(layout).resolve(390.dp))
            assertEquals(layout, ArDevicePolicy.Fixed(layout).resolve(2560.dp))
        }
    }
}
