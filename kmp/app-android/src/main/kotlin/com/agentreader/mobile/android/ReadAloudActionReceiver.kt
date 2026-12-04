package com.agentreader.mobile.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Notification buttons go through a broadcast instead of the service's own intents: the service may
 * be recreated between taps, and a broadcast always reaches the host that owns the controller.
 */
class ReadAloudActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE = "com.agentreader.mobile.READ_ALOUD_PAUSE"
        const val ACTION_RESUME = "com.agentreader.mobile.READ_ALOUD_RESUME"
        const val ACTION_PREVIOUS = "com.agentreader.mobile.READ_ALOUD_PREVIOUS"
        const val ACTION_NEXT = "com.agentreader.mobile.READ_ALOUD_NEXT"
        const val ACTION_STOP = "com.agentreader.mobile.READ_ALOUD_STOP_ACTION"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val host = (context.applicationContext as? AgentReaderApplication)?.readAloud ?: return
        when (intent.action) {
            ACTION_PAUSE -> host.controller.pause()
            ACTION_RESUME -> host.controller.start()
            ACTION_PREVIOUS -> host.controller.previousSentence()
            ACTION_NEXT -> host.controller.nextSentence()
            ACTION_STOP -> host.controller.stop()
        }
    }
}
