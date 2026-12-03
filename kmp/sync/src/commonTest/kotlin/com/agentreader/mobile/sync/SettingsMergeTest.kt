package com.agentreader.mobile.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsMergeTest {

    private fun state(
        values: Map<String, String>,
        mtimes: Map<String, Stamp> = emptyMap(),
        tombstones: Map<String, Stamp> = emptyMap(),
    ) = SettingsState(values = values, mtimes = mtimes, tombstones = tombstones)

    private val base = state(
        values = mapOf("ocrLang" to "chi_sim+eng", "ttsEngineMode" to "auto"),
        mtimes = mapOf(
            "ocrLang" to Stamp(10, "a"),
            "ttsEngineMode" to Stamp(10, "a"),
        ),
    )

    @Test
    fun independentEditsBothLand() {
        val local = state(
            mapOf("ocrLang" to "eng", "ttsEngineMode" to "auto"),
            mapOf("ocrLang" to Stamp(20, "a"), "ttsEngineMode" to Stamp(10, "a")),
        )
        val remote = state(
            mapOf("ocrLang" to "chi_sim+eng", "ttsEngineMode" to "local-first"),
            mapOf("ocrLang" to Stamp(10, "a"), "ttsEngineMode" to Stamp(21, "b")),
        )
        val result = mergeSettings(base, local, remote)
        assertEquals("eng", result.state.values["ocrLang"])
        assertEquals("local-first", result.state.values["ttsEngineMode"])
        assertTrue(result.conflicts.isEmpty())
    }

    @Test
    fun equalValuesKeepTheLaterStamp() {
        val local = state(mapOf("ocrLang" to "eng"), mapOf("ocrLang" to Stamp(20, "a")))
        val remote = state(mapOf("ocrLang" to "eng"), mapOf("ocrLang" to Stamp(30, "b")))
        val merged = mergeSettings(base, local, remote)
        assertEquals(Stamp(30, "b"), merged.state.mtimes["ocrLang"])
        assertTrue(merged.conflicts.isEmpty())
    }

    @Test
    fun deleteAgainstModifyKeepsTheValueAndReportsAConflict() {
        // The local side deleted `ocrLang`; the remote side changed it instead.
        val local = state(
            mapOf("ttsEngineMode" to "auto"),
            mapOf("ttsEngineMode" to Stamp(10, "a")),
        )
        val remote = state(
            mapOf("ocrLang" to "eng", "ttsEngineMode" to "auto"),
            mapOf("ocrLang" to Stamp(25, "b"), "ttsEngineMode" to Stamp(10, "a")),
        )
        val merged = mergeSettings(base, local, remote)
        assertEquals("eng", merged.state.values["ocrLang"])
        val conflict = merged.conflicts.single()
        assertEquals("delete-vs-modify", conflict.reason)
        assertEquals("remote", conflict.winner)
    }

    @Test
    fun withoutBaseAbsenceIsNotDeletion() {
        val local = state(emptyMap())
        val remote = state(mapOf("ocrLang" to "eng"), mapOf("ocrLang" to Stamp(5, "b")))
        val merged = mergeSettings(null, local, remote)
        assertEquals("eng", merged.state.values["ocrLang"])
        assertTrue(merged.conflicts.isEmpty())
    }

    @Test
    fun withoutBaseBothChangedRemoteWins() {
        val local = state(mapOf("ocrLang" to "eng"), mapOf("ocrLang" to Stamp(9, "a")))
        val remote = state(mapOf("ocrLang" to "chi_sim"), mapOf("ocrLang" to Stamp(1, "b")))
        val merged = mergeSettings(null, local, remote)
        // Not by clock: the remote is the configuration already in use.
        assertEquals("chi_sim", merged.state.values["ocrLang"])
        assertEquals("remote", merged.conflicts.single().winner)
    }

    @Test
    fun bothChangedUsesTheLaterStamp() {
        val local = state(mapOf("ocrLang" to "eng"), mapOf("ocrLang" to Stamp(40, "a")))
        val remote = state(mapOf("ocrLang" to "chi_sim"), mapOf("ocrLang" to Stamp(41, "b")))
        val merged = mergeSettings(base, local, remote)
        assertEquals("chi_sim", merged.state.values["ocrLang"])
        assertEquals("both-changed", merged.conflicts.single().reason)
    }

    @Test
    fun sanitizeDropsSecretsPathsAndCredentials() {
        val raw = state(
            values = mapOf(
                "ocrLang" to "eng",
                "apiKey" to "secret",
                "ttsSherpaModelDir" to "/Users/me/models",
                "webSearchBaseUrl" to "https://x.test/?api_key=abc",
                "agentMaxTurns" to "8",
            ),
        )
        val sanitized = SettingsSanitizer.sanitize(raw)
        assertEquals(setOf("ocrLang", "agentMaxTurns"), sanitized.state.values.keys)
        assertEquals(setOf("apiKey", "ttsSherpaModelDir", "webSearchBaseUrl"), sanitized.dropped.toSet())
    }

    @Test
    fun sanitizeDropsSecretTombstones() {
        val raw = state(
            values = emptyMap(),
            tombstones = mapOf("ocrLang" to Stamp(1, "a"), "apiKey" to Stamp(2, "a")),
        )
        val sanitized = SettingsSanitizer.sanitize(raw)
        assertEquals(setOf("ocrLang"), sanitized.state.tombstones.keys)
    }

    @Test
    fun appliedStateDeletesSyncableKeysMissingFromMerged() {
        val raw = mapOf("ocrLang" to "eng", "ttsSherpaModelDir" to "/Users/me/models")
        val merged = state(mapOf("agentMaxTurns" to "8"))
        val next = applyMergedSettings(raw, merged)
        assertEquals("8", next["agentMaxTurns"])
        assertEquals("/Users/me/models", next["ttsSherpaModelDir"])
        assertEquals(null, next["ocrLang"])
    }

    @Test
    fun deviceIdentityNeverLeavesTheMachine() {
        val local = state(mapOf("syncDeviceId" to "dev-a", "ocrLang" to "eng"))
        val remote = state(
            mapOf("syncDeviceId" to "dev-b", "ocrLang" to "eng"),
            mtimes = mapOf("syncDeviceId" to Stamp(99, "b"), "ocrLang" to Stamp(10, "a")),
        )

        val result = mergeSettings(base = null, localRaw = local, remoteRaw = remote)

        assertTrue(!result.state.values.containsKey("syncDeviceId"), result.state.values.toString())
        assertTrue(result.conflicts.none { it.key == "syncDeviceId" }, "device identity is not a conflict")
        assertEquals("eng", result.state.values["ocrLang"])
    }

    @Test
    fun sanitizeDropsTheDeviceId() {
        val sanitized = SettingsSanitizer.sanitize(state(mapOf("syncDeviceId" to "dev-a", "ocrLang" to "eng")))
        assertTrue(!sanitized.state.values.containsKey("syncDeviceId"))
        assertTrue(sanitized.dropped.contains("syncDeviceId"))
    }
}
