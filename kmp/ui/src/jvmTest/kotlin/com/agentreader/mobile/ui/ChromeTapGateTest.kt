package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A tap on the page shows or hides the reader's bars, and the tap can reach two handlers: KitePDF's
 * own "stray tap" callback and the pointer handler on the page. Two toggles for one finger would
 * cancel each other, so the gate lets the first report through and drops the duplicate.
 */
class ChromeTapGateTest {

    @Test
    fun oneTapTogglesOnce() {
        val gate = ChromeTapGate(windowMs = 250)
        assertTrue(gate.accept(1_000), "the first report of a tap toggles")
        assertFalse(gate.accept(1_000), "the same finger reported again does not")
        assertFalse(gate.accept(1_180), "a second report inside the window is still the same tap")
    }

    @Test
    fun aLaterTapTogglesAgain() {
        val gate = ChromeTapGate(windowMs = 250)
        assertTrue(gate.accept(1_000))
        assertTrue(gate.accept(1_250), "the window is the minimum gap, not a lock")
        assertTrue(gate.accept(2_000))
    }

    @Test
    fun aClockAtZeroIsAnOrdinaryTime() {
        val gate = ChromeTapGate(windowMs = 250)
        assertTrue(gate.accept(0), "nothing special about the epoch")
        assertFalse(gate.accept(200))
        assertTrue(gate.accept(400))
    }
}
