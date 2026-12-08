package com.agentreader.mobile.tts

import kotlin.concurrent.Volatile
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.darwin.NSObject
import kotlinx.cinterop.ObjCSignatureOverride
import kotlin.coroutines.resume

/**
 * The device voice on iOS: `AVSpeechSynthesizer`.
 *
 * Same rationale as the Android engine — it ships with the OS, needs no model download, and works
 * offline for the voices the user has installed. `AVSpeechUtterance` reports completion through a
 * delegate, so [speak] suspends until the sentence finishes, is cancelled, or fails.
 */
class IosSystemTtsEngine : TtsEngine, SystemVoiceEngine {

    override val id: String = "system"
    override val label: String = "本机语音（系统朗读）"
    override val offline: Boolean get() = true

    private val synthesizer = AVSpeechSynthesizer()

    /** The delegate must stay reachable for as long as the synthesizer lives. */
    private val delegate = Delegate()

    @Volatile
    private var pending: ((SpeakOutcome) -> Unit)? = null

    /** A voice the user picked in 设置 → 朗读; null means "a voice for the text's language". */
    @Volatile
    private var selectedVoiceId: String? = null

    init {
        synthesizer.delegate = delegate
    }

    override suspend fun isAvailable(): Boolean = true

    override suspend fun speak(request: SpeakRequest): SpeakOutcome {
        if (request.text.isBlank()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.BadInput, "没有可朗读的文字"))
        }
        // One utterance at a time: a new sentence cancels whatever is still speaking.
        synthesizer.stopSpeakingAtBoundary(platform.AVFAudio.AVSpeechBoundary.AVSpeechBoundaryImmediate)

        val utterance = AVSpeechUtterance.speechUtteranceWithString(request.text)
        utterance.voice = selectedVoiceId?.let { AVSpeechSynthesisVoice.voiceWithIdentifier(it) }
            ?: AVSpeechSynthesisVoice.voiceWithLanguage(request.languageTag)
            ?: AVSpeechSynthesisVoice.voiceWithLanguage("zh-CN")
        utterance.rate = (AVSpeechUtteranceDefaultSpeechRate * request.rate).coerceIn(0.1f, 1.0f)
        utterance.pitchMultiplier = request.pitch.coerceIn(0.5f, 2f)

        return suspendCancellableCoroutine { continuation ->
            pending = { outcome -> if (continuation.isActive) continuation.resume(outcome) }
            continuation.invokeOnCancellation { pending = null }
            synthesizer.speakUtterance(utterance)
        }
    }

    // --- the settings page's view of this engine ------------------------------------------------

    override suspend fun status(): SystemVoiceStatus {
        val picked = selectedVoiceId?.let { AVSpeechSynthesisVoice.voiceWithIdentifier(it) }
        val fallback = AVSpeechSynthesisVoice.voiceWithLanguage("zh-CN")
        return SystemVoiceStatus(
            available = fallback != null || picked != null,
            detail = if (fallback != null || picked != null) "已就绪，离线可用" else "这台设备没有中文系统语音",
            current = picked?.name ?: fallback?.name.orEmpty(),
        )
    }

    override suspend fun voices(): List<SystemVoice> =
        AVSpeechSynthesisVoice.speechVoices()
            .filterIsInstance<AVSpeechSynthesisVoice>()
            .filter { it.language.startsWith("zh") }
            .map {
                SystemVoice(
                    id = it.identifier,
                    label = it.name + languageSuffix(it.language),
                    languageTag = it.language,
                )
            }

    override suspend fun selectVoice(id: String?) {
        selectedVoiceId = id
    }

    override suspend fun audition(text: String, rate: Float): SpeakOutcome =
        speak(SpeakRequest(text, rate = rate))

    /** iOS has no per-app screen for voices; the system one is Settings → Accessibility. */
    override fun canOpenSystemSettings(): Boolean = false

    override fun openSystemSettings(): Boolean = false

    override fun stop() {
        synthesizer.stopSpeakingAtBoundary(platform.AVFAudio.AVSpeechBoundary.AVSpeechBoundaryImmediate)
        pending?.let { it(SpeakOutcome.Stopped) }
        pending = null
    }

    override fun close() {
        stop()
        synthesizer.delegate = null
    }

    private inner class Delegate : NSObject(), AVSpeechSynthesizerDelegateProtocol {

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didFinishSpeechUtterance: AVSpeechUtterance,
        ) {
            pending?.let { it(SpeakOutcome.Spoken) }
            pending = null
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didCancelSpeechUtterance: AVSpeechUtterance,
        ) {
            // A cancel we did not ask for still ends this sentence; resume the caller.
            pending?.let { it(SpeakOutcome.Stopped) }
            pending = null
        }
    }
}
