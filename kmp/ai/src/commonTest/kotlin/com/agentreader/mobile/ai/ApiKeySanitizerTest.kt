package com.agentreader.mobile.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bug these tests come from: a 400 error message was pasted into the (masked) API Key field,
 * and the next request died building a header — `Header value 'Bearer HTTP 400: …' contains illegal
 * character '\n'` — which reads like a crash, not like "your key is wrong".
 */
class ApiKeySanitizerTest {

    @Test
    fun aTrailingNewlineIsNotPartOfAnyKey() {
        assertEquals("sk-abc123", sanitizeApiKey("sk-abc123\n"))
        assertEquals("sk-abc123", sanitizeApiKey("  sk-abc123  \r\n"))
        assertEquals("sk-abc123", sanitizeApiKey("sk-\nabc\n123"))
        assertEquals("", sanitizeApiKey("\n \t "))
    }

    @Test
    fun aPastedErrorMessageIsRecognisedAsNotAKey() {
        val pasted = "HTTP 400: Request is missing x-opencode-session and cannot be routed efficiently. " +
            "Please see https://opencode.ai/docs/console/go/#where-can-i-use-it\n"
        assertTrue(looksLikePastedError(pasted))

        val failure = runCatching { requireApiKey(pasted) }.exceptionOrNull()
        assertTrue(failure is AiException, "expected AiException, got $failure")
        assertTrue(failure.message!!.contains("不是密钥"), failure.message)

        // The settings page shows the same verdict, without the exception.
        assertTrue(apiKeyProblem(pasted)!!.contains("报错信息"))
    }

    @Test
    fun jsonHtmlUrlsAndProseAreNotKeys() {
        assertTrue(looksLikePastedError("""{"error":{"type":"MissingSessionID"}}"""))
        assertTrue(looksLikePastedError("<html><body>gateway</body></html>"))
        assertTrue(looksLikePastedError("https://platform.openai.com/api-keys"))
        assertTrue(looksLikePastedError("密钥在这儿"))
        assertTrue(looksLikePastedError("k".repeat(600)))
    }

    @Test
    fun realLookingKeysPassThroughUntouched() {
        for (key in listOf("sk-proj-abc123", "sk-ant-api03-x_y-z", "nvapi-AbCdEf123", "a1b2c3d4-e5f6")) {
            assertFalse(looksLikePastedError(key), key)
            assertEquals(key, requireApiKey(key))
            assertNull(apiKeyProblem(key), key)
        }
    }

    @Test
    fun anEmptyKeySaysSoInsteadOfSendingAnEmptyBearer() {
        val failure = runCatching { requireApiKey("   ") }.exceptionOrNull()
        assertTrue(failure is AiException)
        assertTrue(failure.message!!.contains("API Key"), failure.message)
    }

    @Test
    fun innerWhitespaceIsReportedButStillFixable() {
        // The hint tells the user; the header value itself is cleaned, so the key still works.
        assertEquals("sk-abc123", requireApiKey("sk-abc 123"))
        assertTrue(apiKeyProblem("sk-abc 123")!!.contains("空格"))
    }
}
