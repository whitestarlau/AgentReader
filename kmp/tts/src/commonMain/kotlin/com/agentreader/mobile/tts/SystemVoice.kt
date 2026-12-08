package com.agentreader.mobile.tts

/**
 * One voice the device's own speech engine can speak with.
 *
 * [id] is whatever the platform calls it — Android's `Voice.name`, iOS's voice identifier, macOS
 * `say`'s voice name — because that is the only handle the platform gives back.
 */
data class SystemVoice(
    val id: String,
    /** What the settings page shows, e.g. "中文（中国） · 需联网". */
    val label: String,
    val languageTag: String,
)

/**
 * "· 台湾" / "· 香港" for a Chinese voice that is not mainland Mandarin, empty otherwise.
 *
 * Apple ships the same voice name for zh_CN, zh_TW and zh_HK ("Eddy", "Flo"), so a label built
 * from the name alone shows the same chip three times and the user cannot tell them apart.
 */
internal fun languageSuffix(languageTag: String): String = when {
    languageTag.startsWith("zh-TW", ignoreCase = true) || languageTag.startsWith("zh-Hant", ignoreCase = true) -> " · 台湾"
    languageTag.startsWith("zh-HK", ignoreCase = true) -> " · 香港"
    languageTag.startsWith("zh", ignoreCase = true) -> ""
    else -> " · $languageTag"
}

/** What the device voice says about itself, for 设置 → 朗读. */
data class SystemVoiceStatus(
    val available: Boolean,
    /** One line the settings page shows as-is: "已就绪，离线可用" / "还没有中文语音包". */
    val detail: String,
    /** The voice in use, when the platform can name it. */
    val current: String = "",
)

/**
 * The platform's own speech engine, as 设置 → 朗读 needs it: whether it works, which voices are
 * installed, and where to install more.
 *
 * Only the device engine implements this. The online engines have no device voice to configure —
 * they are configured by endpoint and key — so the settings page must not pretend otherwise.
 */
interface SystemVoiceEngine {
    suspend fun status(): SystemVoiceStatus

    /** Installed voices that can read Chinese, best first. Empty when the platform hides them. */
    suspend fun voices(): List<SystemVoice>

    /** Picks a voice by [id] for later sentences; null goes back to the platform default. */
    suspend fun selectVoice(id: String?)

    /** Speaks [text] once with the chosen voice, for the 试听 button. */
    suspend fun audition(text: String, rate: Float): SpeakOutcome

    /** Stops an audition that is still speaking. */
    fun stop()

    /** Whether [openSystemSettings] has anywhere to go on this platform. */
    fun canOpenSystemSettings(): Boolean

    /** Opens the system's own TTS settings (Android); false where there is nothing to open. */
    fun openSystemSettings(): Boolean
}
