package com.agentreader.mobile.tts

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Vectors produced by the desktop build's TypeScript implementation
 * (`packages/app/src/main/tts/edge-token.ts`) for the same inputs. If these drift, the two apps
 * disagree about the token and one of them starts getting HTTP 403 from the Edge endpoint.
 */
class EdgeTokenTest {

    @Test
    fun tokensMatchTheDesktopImplementation() {
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            edgeSecMsGec(nowMs = 1_700_000_000_000L),
        )
        assertEquals(
            "B029A7426816F097-4579D112DC47FC3BF432B499C0A282F427C659474AF9BF5FA33CE2C003F9E9C2",
            edgeSecMsGec(nowMs = 1_750_000_000_123L),
        )
        assertEquals(
            "B538F7BBB3CD8361-E46801D7149FAB338E06D8EE425515989069F4E177D2D6E7B0E7B586BD9F1D86",
            edgeSecMsGec(nowMs = 1_765_000_000_000L),
        )
    }

    @Test
    fun theHashHalfIsPlainSha256() {
        assertEquals(
            "4AE659992D9369B6-6118B52640EF6F2D092ECE3E1805C6D496FECCD30429F4C03AEC4B2BD364B5A8",
            edgeHashSecMsGecV2("12345678901234567ABC"),
        )
    }

    @Test
    fun theClockOffsetIsAppliedBeforeFlooring() {
        // 2_000 ms of skew lands inside the same five-minute bucket, 300 s does not.
        assertEquals(
            edgeSecMsGec(nowMs = 1_700_000_000_000L),
            edgeSecMsGec(clockOffsetMs = 2_000L, nowMs = 1_700_000_000_000L),
        )
        assertEquals(
            edgeSecMsGec(nowMs = 1_700_000_300_000L),
            edgeSecMsGec(clockOffsetMs = 300_000L, nowMs = 1_700_000_000_000L),
        )
    }
}
