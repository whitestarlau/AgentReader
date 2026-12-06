package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Electron build ships a provider catalog so nobody types `https://api.openai.com/v1` from
 * memory. These tests pin the same promise for the KMP settings page: a preset knows its address,
 * its API flavour and at least one model, and the endpoint preview tells the truth.
 */
class AiPresetsTest {

    @Test
    fun everyPresetIsUsableWithoutTypingAnAddress() {
        assertTrue(AiProviderPresets.isNotEmpty())
        for (preset in AiProviderPresets) {
            assertTrue(preset.baseUrl.startsWith("https://"), preset.id)
            assertTrue(preset.baseUrl.trimEnd('/').endsWith("/v1"), preset.id)
            assertTrue(preset.api == "openai" || preset.api == "anthropic", preset.id)
            assertTrue(preset.models.isNotEmpty(), "${preset.id} needs a default model")
            assertTrue(preset.keyEnv.endsWith("_API_KEY"), preset.id)
        }
    }

    @Test
    fun theElectronCatalogIsCovered() {
        // The five the desktop app registers in packages/ai/src/config/builtin.ts.
        for (id in listOf("openai", "anthropic", "deepseek", "opencode", "opencode-go")) {
            assertNotNull(AiProviderPresets.firstOrNull { it.id == id }, "missing preset $id")
        }
        assertEquals(
            "https://api.deepseek.com/v1",
            AiProviderPresets.first { it.id == "deepseek" }.baseUrl,
        )
    }

    @Test
    fun aConfiguredAddressMatchesItsPresetWhateverTheTrailingSlash() {
        assertEquals("openai", matchProviderPreset("https://api.openai.com/v1")?.id)
        assertEquals("openai", matchProviderPreset(" https://API.OpenAI.com/v1/ ")?.id)
        assertEquals("anthropic", matchProviderPreset("https://api.anthropic.com/v1/")?.id)
        assertNull(matchProviderPreset(""))
        assertNull(matchProviderPreset("http://localhost:8080/v1"))
    }

    @Test
    fun theEndpointPreviewShowsThePathThatWillBeCalled() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            aiChatEndpoint("https://api.openai.com/v1/", "openai"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            aiChatEndpoint("https://api.anthropic.com/v1", "anthropic"),
        )
        assertEquals("", aiChatEndpoint("   ", "openai"))
    }

    @Test
    fun theKeyEnvironmentVariableFollowsTheEndpoint() {
        assertEquals("DEEPSEEK_API_KEY", providerKeyEnv("https://api.deepseek.com/v1", "openai"))
        assertEquals("ANTHROPIC_API_KEY", providerKeyEnv("", "anthropic"))
        assertEquals("OPENAI_API_KEY", providerKeyEnv("", "openai"))
        assertEquals("OPENAI_API_KEY", providerKeyEnv("http://localhost:11434/v1", "openai"))
    }

    @Test
    fun searchBackendsSayWhichOnesNeedAKey() {
        val duck = assertNotNull(matchSearchBackend("duckduckgo"))
        assertFalse(duck.needsKey, "DuckDuckGo works with no key at all")
        assertNull(searchKeyEnv("duckduckgo"))

        for (id in listOf("tavily", "brave", "exa")) {
            val preset = assertNotNull(matchSearchBackend(id), "missing backend $id")
            assertTrue(preset.needsKey, "$id needs a key")
            assertNotNull(searchKeyEnv(id), "$id needs an environment variable")
        }
        assertNull(matchSearchBackend("something-else"))
    }
}
