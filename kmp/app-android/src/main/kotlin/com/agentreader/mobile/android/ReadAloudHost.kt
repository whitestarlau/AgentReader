package com.agentreader.mobile.android

import android.content.Context
import com.agentreader.mobile.tts.AndroidSystemTtsEngine
import com.agentreader.mobile.tts.ReadAloudController
import com.agentreader.mobile.tts.ReadAloudState
import com.agentreader.mobile.tts.TtsChain
import com.agentreader.mobile.tts.TtsEngineMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Application-scoped owner of read-aloud.
 *
 * Read-aloud must survive the activity being backgrounded, rotated, or recreated while the screen
 * is off, so the controller cannot live in a composition. The activity attaches its reader (text
 * provider + page turner) and detaches it when the reader goes away; the foreground service keeps
 * the process alive and provides the lock-screen controls.
 */
class ReadAloudHost(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val deviceVoice = AndroidSystemTtsEngine(context)

    /** Online speech, configured from settings; the cache keeps re-reads free. */
    private val onlineVoice = com.agentreader.mobile.tts.createOpenAiTtsEngine(
        config = { configProvider() },
        cacheDirectory = java.io.File(context.filesDir, "tts-cache").absolutePath,
    )

    /** 微软的免费朗读端点；不需要 Key，用不用由设置里的开关决定。 */
    private val edgeVoice = com.agentreader.mobile.tts.createEdgeTtsEngine(
        config = { edgeConfigProvider() },
        cacheDirectory = java.io.File(context.filesDir, "tts-cache").absolutePath,
    )

    private var configProvider: () -> com.agentreader.mobile.tts.OpenAiTtsConfig = {
        com.agentreader.mobile.tts.OpenAiTtsConfig(baseUrl = "", apiKey = "")
    }

    private var edgeConfigProvider: () -> com.agentreader.mobile.tts.EdgeTtsConfig = {
        com.agentreader.mobile.tts.EdgeTtsConfig(enabled = false)
    }

    val controller = ReadAloudController(
        scope = scope,
        // Edge 排在系统语音前面：好听得多，而且失败会自动落到本机语音（auto 模式）。
        chain = TtsChain(listOf(deviceVoice, onlineVoice, edgeVoice), TtsEngineMode.Auto),
        textProvider = { "" },
    )

    /** True while a document is open and the reader has registered its text provider. */
    var readerAttached: Boolean = false
        private set

    fun attachReader(text: () -> String, nextPage: suspend () -> Boolean) {
        controller.textProvider = text
        controller.onRequestNextPage = nextPage
        readerAttached = true
    }

    fun detachReader() {
        readerAttached = false
        controller.textProvider = { "" }
        controller.onRequestNextPage = null
        controller.skipSegment = null
        if (controller.status.state != ReadAloudState.Idle) controller.stop()
    }

    /** Speed and policy come from `settings.json`, read when a document is opened. */
    fun applyPreferences(rate: Float, engineMode: TtsEngineMode) {
        controller.rate = rate
        controller.updateEngineMode(engineMode)
    }

    /**
     * Points the online engine at whatever the settings now say. Called on every read start, so a
     * newly entered endpoint or key takes effect without restarting.
     */
    fun applyOnlineConfig(config: () -> com.agentreader.mobile.tts.OpenAiTtsConfig) {
        configProvider = config
    }

    /** Edge 的开关与音色；和在线语音一样每次开始朗读前重读，设置改完立即生效。 */
    fun applyEdgeConfig(config: () -> com.agentreader.mobile.tts.EdgeTtsConfig) {
        edgeConfigProvider = config
    }

    fun isSpeaking(): Boolean = controller.status.state != ReadAloudState.Idle

    fun close() {
        controller.close()
        scope.cancel()
    }
}
