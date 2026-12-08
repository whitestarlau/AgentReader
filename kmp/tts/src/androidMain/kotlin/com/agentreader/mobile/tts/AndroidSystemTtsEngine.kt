package com.agentreader.mobile.tts

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * The device voice: Android's own `TextToSpeech`.
 *
 * Chosen as the first mobile engine because it needs no download, no model files and no network
 * for installed voices — the exact profile the sherpa/ONNX route would take weeks to reach. It
 * speaks asynchronously and reports progress through a listener, so [speak] suspends until the
 * utterance finishes, fails, or the user stops it.
 */
class AndroidSystemTtsEngine(context: Context) : TtsEngine, SystemVoiceEngine {

    override val id: String = "system"
    override val label: String = "本机语音（系统 TTS）"
    override val offline: Boolean get() = true

    private val appContext = context.applicationContext

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var ready = false

    @Volatile
    private var failedToStart = false

    /** Pending utterances: id → continuation to resume when the engine reports back. */
    private val pending = ConcurrentHashMap<String, (SpeakOutcome) -> Unit>()

    @Volatile
    private var stoppedByUser = false

    /** A voice the user picked in 设置 → 朗读; null means "whatever the system prefers". */
    @Volatile
    private var selectedVoiceId: String? = null

    private suspend fun ensureStarted(): Boolean {
        if (ready) return true
        if (failedToStart) return false
        return withContext(Dispatchers.Main) {
            if (ready) return@withContext true
            suspendCancellableCoroutine { continuation ->
                val engine = TextToSpeech(appContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ready = true
                        if (continuation.isActive) continuation.resume(true)
                    } else {
                        failedToStart = true
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                tts = engine
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit

                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { pending.remove(it)?.invoke(SpeakOutcome.Spoken) }
                    }

                    @Deprecated("Kept for API 21 compatibility; Android calls the int overload.")
                    override fun onError(utteranceId: String?) {
                        fail(utteranceId, "系统语音报告了一个错误")
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        fail(utteranceId, describe(errorCode))
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        utteranceId?.let { pending.remove(it)?.invoke(SpeakOutcome.Stopped) }
                    }

                    private fun fail(utteranceId: String?, message: String) {
                        utteranceId?.let {
                            pending.remove(it)?.invoke(
                                SpeakOutcome.Failed(TtsError(TtsErrorCode.Engine, message)),
                            )
                        }
                    }
                })
            }
        }
    }

    /** The platform's error codes mean nothing to a reader; these are the ones users actually hit. */
    private fun describe(errorCode: Int): String = when (errorCode) {
        TextToSpeech.ERROR_SERVICE -> "系统语音服务不可用"
        TextToSpeech.ERROR_SYNTHESIS -> "系统语音无法合成这段文字（可能没有安装中文语音包）"
        TextToSpeech.ERROR_OUTPUT -> "没有可用的音频输出"
        TextToSpeech.ERROR_NETWORK, TextToSpeech.ERROR_NETWORK_TIMEOUT ->
            "在线语音包需要网络，当前连不上"
        TextToSpeech.ERROR_NOT_INSTALLED_YET -> "语音数据还没下载完"
        TextToSpeech.ERROR_INVALID_REQUEST -> "这段文字太长或格式不受支持"
        else -> "系统语音出错（$errorCode）"
    }

    override suspend fun isAvailable(): Boolean {
        if (!ensureStarted()) return false
        val engine = tts ?: return false
        val chinese = engine.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE)
        return chinese != TextToSpeech.LANG_MISSING_DATA && chinese != TextToSpeech.LANG_NOT_SUPPORTED
    }

    override suspend fun speak(request: SpeakRequest): SpeakOutcome {
        if (request.text.isBlank()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.BadInput, "没有可朗读的文字"))
        }
        if (!ensureStarted()) {
            return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, "系统语音没有启动"))
        }
        val engine = tts
            ?: return SpeakOutcome.Failed(TtsError(TtsErrorCode.Unavailable, "系统语音没有启动"))

        val picked = selectedVoiceId?.let { id -> installedVoices().firstOrNull { it.name == id } }
        if (picked != null) {
            // A voice names its own language, so setting it replaces setLanguage().
            engine.voice = picked
        } else {
            val locale = Locale.forLanguageTag(request.languageTag)
            val availability = engine.isLanguageAvailable(locale)
            if (availability == TextToSpeech.LANG_MISSING_DATA || availability == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Fall back to the default language rather than staying silent.
                engine.language = Locale.getDefault()
            } else {
                engine.language = locale
            }
        }
        engine.setSpeechRate(request.rate.coerceIn(0.5f, 2.5f))
        engine.setPitch(request.pitch.coerceIn(0.5f, 2f))

        stoppedByUser = false
        val utteranceId = UUID.randomUUID().toString()
        return suspendCancellableCoroutine { continuation ->
            pending[utteranceId] = { outcome ->
                if (continuation.isActive) continuation.resume(outcome)
            }
            continuation.invokeOnCancellation { pending.remove(utteranceId) }

            val result = engine.speak(request.text, TextToSpeech.QUEUE_FLUSH, Bundle(), utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                pending.remove(utteranceId)
                if (continuation.isActive) {
                    continuation.resume(
                        SpeakOutcome.Failed(TtsError(TtsErrorCode.Engine, "系统语音拒绝了这段文字")),
                    )
                }
            }
        }
    }

    // --- the settings page's view of this engine ------------------------------------------------

    private fun installedVoices(): List<Voice> =
        runCatching { tts?.voices?.toList().orEmpty() }.getOrDefault(emptyList())

    /** Chinese voices first, the offline ones before the ones that want the network. */
    private fun chineseVoices(): List<Voice> = installedVoices()
        .filter { it.locale.language == "zh" }
        .sortedWith(
            compareByDescending<Voice> { it.locale.country == "CN" }
                .thenBy { it.isNetworkConnectionRequired },
        )

    override suspend fun status(): SystemVoiceStatus {
        if (!ensureStarted()) {
            return SystemVoiceStatus(false, "系统语音服务没有启动，这台设备可能没有语音引擎")
        }
        val engine = tts ?: return SystemVoiceStatus(false, "系统语音服务没有启动")
        val chinese = runCatching { engine.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        val ready = chinese != TextToSpeech.LANG_MISSING_DATA && chinese != TextToSpeech.LANG_NOT_SUPPORTED
        val picked = selectedVoiceId?.let { id -> installedVoices().firstOrNull { it.name == id } }
        return SystemVoiceStatus(
            available = ready,
            detail = when {
                !ready && chinese == TextToSpeech.LANG_MISSING_DATA -> "系统语音已安装，但还没有中文语音包"
                !ready -> "这台设备的系统语音不支持中文"
                picked != null -> "已就绪 · ${picked.locale.getDisplayName(Locale.getDefault())}"
                else -> "已就绪，离线可用"
            },
            current = picked?.name.orEmpty(),
        )
    }

    override suspend fun voices(): List<SystemVoice> {
        if (!ensureStarted()) return emptyList()
        val seen = mutableSetOf<String>()
        return chineseVoices().mapNotNull { voice ->
            val label = buildString {
                append(voice.locale.getDisplayName(Locale.getDefault()))
                if (voice.isNetworkConnectionRequired) append(" · 需联网")
            }
            if (!seen.add(label)) return@mapNotNull null
            SystemVoice(id = voice.name, label = label, languageTag = voice.locale.toLanguageTag())
        }
    }

    override suspend fun selectVoice(id: String?) {
        selectedVoiceId = id
        if (!ensureStarted()) return
        val engine = tts ?: return
        if (id == null) {
            runCatching { engine.language = Locale.forLanguageTag("zh-CN") }
        } else {
            installedVoices().firstOrNull { it.name == id }?.let { voice ->
                runCatching { engine.voice = voice }
            }
        }
    }

    override suspend fun audition(text: String, rate: Float): SpeakOutcome =
        speak(SpeakRequest(text, rate = rate))

    /**
     * The screen that installs voice data. Android has no public constant for it, so the OEM key
     * is tried first and the general settings screen is the fallback.
     */
    override fun canOpenSystemSettings(): Boolean = true

    override fun openSystemSettings(): Boolean = runCatching {
        appContext.startActivity(
            Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.recoverCatching {
        appContext.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    override fun stop() {
        stoppedByUser = true
        tts?.stop()
        // Whatever was playing will not report back after stop(); release waiters now.
        val waiting = pending.keys.toList()
        for (key in waiting) pending.remove(key)?.invoke(SpeakOutcome.Stopped)
    }

    override fun close() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
