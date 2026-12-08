package com.agentreader.mobile.ui

import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.tts.IosReadAloudBridge
import com.agentreader.mobile.tts.IosSystemTtsEngine
import com.agentreader.mobile.tts.ReadAloudController
import com.agentreader.mobile.tts.TtsChain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * iOS read-aloud owner: the controller plus the audio-session / lock-screen plumbing.
 *
 * The controller lives as long as the Compose screen does. With `UIBackgroundModes: audio` and the
 * `.playback` session it keeps speaking when the screen locks, which is what the Android
 * foreground service gives us on the other platform.
 */
class IosReadAloudController(settings: SettingsFile) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val deviceVoice = IosSystemTtsEngine()

    val controller = ReadAloudController(
        scope = scope,
        chain = TtsChain(listOf(deviceVoice), ReadAloudPreference.mode(settings)),
        textProvider = { "" },
        rate = ReadAloudPreference.rate(settings),
    )

    /** 设置 → 朗读 shows this engine's status, voices and 试听. */
    val systemVoice: com.agentreader.mobile.tts.SystemVoiceEngine get() = deviceVoice

    init {
        // The voice picked on this device (or synced from another one) applies from the first page.
        val picked = ReadAloudPreference.systemVoice(settings)
        scope.launch { runCatching { deviceVoice.selectVoice(picked) } }
    }

    private val bridge = IosReadAloudBridge(controller).also { it.install() }

    fun setActive(active: Boolean) {
        if (active) bridge.activate() else bridge.deactivate()
    }

    fun close() {
        bridge.deactivate()
        controller.close()
        scope.cancel()
    }
}
