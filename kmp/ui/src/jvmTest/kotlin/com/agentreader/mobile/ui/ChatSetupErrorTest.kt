package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The chat panel shows a 去设置 shortcut only for configuration failures. A 429 or a timeout must
 * not send the user to the settings page — that would just be another wrong answer.
 */
class ChatSetupErrorTest {

    @Test
    fun configurationFailuresAreRecognised() {
        assertTrue(isAiSetupMessage("还没有填 API Key"))
        assertTrue(isAiSetupMessage("API Key 看起来不是密钥（像是把报错信息粘进来了，71 个字符）。"))
        assertTrue(isAiSetupMessage("还没有填写接口地址：设置 → AI 对话 里选一个提供商即可"))
        assertTrue(isAiSetupMessage("还没有配置 AI 接口"))
    }

    @Test
    fun transportAndProviderFailuresAreNot() {
        assertFalse(isAiSetupMessage("HTTP 401: Invalid credential"))
        assertFalse(isAiSetupMessage("HTTP 429: rate limited"))
        assertFalse(isAiSetupMessage("读取模型列表超时（15s）"))
        assertFalse(isAiSetupMessage("连不上：Connection refused"))
    }
}
