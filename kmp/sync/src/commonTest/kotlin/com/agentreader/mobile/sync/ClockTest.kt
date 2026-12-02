package com.agentreader.mobile.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClockTest {

    @Test
    fun stampsStrictlyIncreaseEvenInTheSameMillisecond() {
        val clock = HlcClock("dev-a", now = { 1_000L })
        val first = clock.next()
        val second = clock.next()
        assertEquals(1_001L, first.at)
        assertEquals(1_002L, second.at)
        assertEquals("dev-a", second.dev)
    }

    @Test
    fun initialTimestampGuardsAgainstClockRollback() {
        val clock = HlcClock("dev-a", initialAt = 5_000L, now = { 1_000L })
        assertEquals(5_001L, clock.next().at)
    }

    @Test
    fun stampsOrderByTimeThenDevice() {
        assertTrue(compareStamps(Stamp(1, "a"), Stamp(2, "a")) < 0)
        assertTrue(compareStamps(Stamp(2, "a"), Stamp(2, "b")) < 0)
        assertEquals(0, compareStamps(Stamp(2, "b"), Stamp(2, "b")))
    }

    @Test
    fun maxStampKeepsTheLaterOne() {
        assertEquals(Stamp(2, "a"), maxStamp(Stamp(1, "z"), Stamp(2, "a")))
        assertEquals(Stamp(1, "z"), maxStamp(Stamp(1, "z"), null))
        assertEquals(null, maxStamp(null, null))
    }
}
