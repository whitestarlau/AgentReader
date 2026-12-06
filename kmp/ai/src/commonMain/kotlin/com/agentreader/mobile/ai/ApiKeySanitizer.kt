package com.agentreader.mobile.ai

/**
 * API keys arrive from three places — a paste, an environment variable, the keychain — and all three
 * pick up whitespace. A trailing newline in a header value is not a harmless typo: the HTTP client
 * refuses to build the request at all
 * (`Header value 'Bearer …' contains illegal character '\n'`), so the user sees a stack-trace-shaped
 * error instead of "your key is wrong".
 *
 * Worse, a password field hides what was pasted, so the wrong content is invisible until something
 * explodes. These helpers make the failure legible: whitespace is stripped silently (it is never
 * part of a key), and text that cannot be a key is reported as such before any request is built.
 */
fun sanitizeApiKey(raw: String): String = raw.filterNot { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }

/** True when [raw] is clearly not a key: another program's error text, JSON, HTML, a URL, or junk. */
fun looksLikePastedError(raw: String): Boolean {
    val text = raw.trim()
    if (text.isEmpty()) return false
    val lower = text.lowercase()
    return lower.startsWith("http ") ||
        lower.startsWith("https://") ||
        lower.startsWith("http/") ||
        lower.startsWith("{") ||
        lower.startsWith("<") ||
        lower.contains("cannot be routed") ||
        lower.contains("\"error\"") ||
        lower.contains("x-opencode-session") ||
        text.length > 512 ||
        // Keys are ASCII; a CJK error message means the clipboard was holding prose.
        text.any { it.code > 0x7e }
}

/**
 * The key to put in an `Authorization` header, or an [AiException] explaining what is wrong with it.
 *
 * Called by every provider before the request, so a bad key can never reach the header builder.
 */
fun requireApiKey(raw: String): String {
    val key = sanitizeApiKey(raw)
    if (key.isEmpty()) throw AiException("还没有填 API Key")
    if (looksLikePastedError(raw)) {
        throw AiException(
            "API Key 看起来不是密钥（像是把报错信息粘进来了，${key.length} 个字符）。" +
                "请在 设置 → AI 对话 里重新粘贴：点「显示」先看清框里是什么。",
        )
    }
    return key
}

/** The same verdict as [requireApiKey], phrased for a settings-page hint. Null when the key looks fine. */
fun apiKeyProblem(raw: String): String? = when {
    raw.isBlank() -> null
    looksLikePastedError(raw) -> "这看起来像报错信息，不像 Key —— 点上面的「显示」看一眼，然后重新粘贴"
    sanitizeApiKey(raw) != raw.trim() -> "Key 里有空格或换行，发送时会自动去掉"
    else -> null
}
