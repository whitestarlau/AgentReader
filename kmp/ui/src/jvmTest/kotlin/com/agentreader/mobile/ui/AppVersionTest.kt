package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The version shown in 设置 → 关于 is generated from `gradle.properties`, not typed. These checks
 * are about the generation actually having happened: a missing property would leave "0.0.0" on
 * screen, which is the kind of thing nobody notices until a release.
 */
class AppVersionTest {

    @Test
    fun theVersionIsARealSemanticVersion() {
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(APP_VERSION), "不是 x.y.z：$APP_VERSION")
        assertFalse(APP_VERSION == "0.0.0", "gradle.properties 里的 agentreader.version 没读到")
    }

    @Test
    fun theProductLineIsTheSameEverywhere() {
        // Bumped together: desktop bundle (short version), Android versionName, iOS Info.plist,
        // and this constant. 0.5.0 is the current line.
        assertEquals("0.5.0", APP_VERSION)
    }
}
