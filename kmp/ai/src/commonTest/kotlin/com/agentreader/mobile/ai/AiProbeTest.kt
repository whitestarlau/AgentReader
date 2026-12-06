package com.agentreader.mobile.ai

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 设置 → AI 对话 → 测试连接 must explain itself before it touches the network. These cases are the
 * ones a user hits first: an empty address, and a missing model name — both would otherwise turn
 * into a confusing 404 from the provider.
 */
class AiProbeTest {

    @Test
    fun aBlankAddressIsReportedWithoutARequest() = runTest {
        val result = probeAiConnection(AiConfig(baseUrl = "   ", apiKey = "k", model = "gpt-4o-mini"))
        assertFalse(result.ok)
        assertTrue(result.message.contains("接口地址"), result.message)
    }

    @Test
    fun aMissingModelIsReportedWithoutARequest() = runTest {
        val result = probeAiConnection(AiConfig(baseUrl = "https://example.invalid/v1", apiKey = "k", model = ""))
        assertFalse(result.ok)
        assertTrue(result.message.contains("模型"), result.message)
    }
}
