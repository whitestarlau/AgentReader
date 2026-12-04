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

/**
 * iOS read-aloud owner: the controller plus the audio-session / lock-screen plumbing.
 *
 * The controller lives as long as the Compose screen does. With `UIBackgroundModes: audio` and the
 * `.playback` session it keeps speaking when the screen locks, which is what the Android
 * foreground service gives us on the other platform.
 */
class IosReadAloudController(settings: SettingsFile) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val controller = ReadAloudController(
        scope = scope,
        chain = TtsChain(listOf(IosSystemTtsEngine()), ReadAloudPreference.mode(settings)),
        textProvider = { "" },
        rate = ReadAloudPreference.rate(settings),
    )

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
