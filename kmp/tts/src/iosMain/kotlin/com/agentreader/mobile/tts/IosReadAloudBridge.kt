package com.agentreader.mobile.tts

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeSpokenAudio
import platform.Foundation.NSNumber
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandHandlerStatus
import platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess

/**
 * iOS plumbing that makes read-aloud work with the screen locked.
 *
 * Two pieces:
 * - an `AVAudioSession` in the `.playback` / `.spokenAudio` category, which is what lets audio
 *   continue in the background at all (together with `UIBackgroundModes: audio`);
 * - `MPNowPlayingInfoCenter` + `MPRemoteCommandCenter`, which put the current sentence on the lock
 *   screen and map its buttons (and headphone/Bluetooth controls) to the same controller calls the
 *   in-app bar uses.
 */
@OptIn(ExperimentalForeignApi::class)
class IosReadAloudBridge(private val controller: ReadAloudController) {

    private var installed = false

    fun install() {
        if (installed) return
        installed = true

        val commands = MPRemoteCommandCenter.sharedCommandCenter()
        commands.playCommand.addTargetWithHandler {
            controller.start()
            MPRemoteCommandHandlerStatusSuccess
        }
        commands.pauseCommand.addTargetWithHandler {
            controller.pause()
            MPRemoteCommandHandlerStatusSuccess
        }
        commands.togglePlayPauseCommand.addTargetWithHandler {
            when (controller.status.state) {
                ReadAloudState.Speaking -> controller.pause()
                ReadAloudState.Paused -> controller.start()
                ReadAloudState.Idle -> controller.start()
            }
            MPRemoteCommandHandlerStatusSuccess
        }
        commands.nextTrackCommand.addTargetWithHandler {
            controller.nextSentence()
            MPRemoteCommandHandlerStatusSuccess
        }
        commands.previousTrackCommand.addTargetWithHandler {
            controller.previousSentence()
            MPRemoteCommandHandlerStatusSuccess
        }
        commands.stopCommand.addTargetWithHandler {
            controller.stop()
            MPRemoteCommandHandlerStatusSuccess
        }

        controller.onStatusChanged = { status -> publish(status) }
    }

    /** Called when the reader starts/stops; keeps the OS from suspending us mid-page. */
    /**
     * `.playback` + `.spokenAudio` is what allows audio with the screen locked and keeps it out of
     * the silent switch. The synthesizer activates the session itself when it starts speaking, so
     * only the category/mode are set here.
     */
    fun activate() {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setMode(AVAudioSessionModeSpokenAudio, error = null)
    }

    fun deactivate() {
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
    }

    private fun publish(status: ReadAloudStatus) {
        val center = MPNowPlayingInfoCenter.defaultCenter()
        if (status.state == ReadAloudState.Idle && status.error == null) {
            center.nowPlayingInfo = null
            return
        }
        if (status.state != ReadAloudState.Idle) activate()

        val playing = status.state == ReadAloudState.Speaking
        center.nowPlayingInfo = mapOf<Any?, Any?>(
            MPMediaItemPropertyTitle to status.text.take(120),
            MPMediaItemPropertyArtist to "朗读 ${status.index + 1}/${status.total}",
            MPNowPlayingInfoPropertyPlaybackRate to NSNumber(double = if (playing) 1.0 else 0.0),
            MPNowPlayingInfoPropertyElapsedPlaybackTime to NSNumber(double = 0.0),
        )
    }

    /** True so callers can check the platform really wired the remote commands. */
    fun isInstalled(): Boolean = installed

    fun unavailable(): MPRemoteCommandHandlerStatus = MPRemoteCommandHandlerStatusCommandFailed
}
