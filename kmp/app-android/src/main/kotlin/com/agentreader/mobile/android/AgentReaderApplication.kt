package com.agentreader.mobile.android

import android.app.Application
import com.agentreader.mobile.secrets.SecretsAndroid

/**
 * Owns the pieces that must outlive an activity: read-aloud (it keeps speaking with the screen off)
 * and the library it reads from.
 */
class AgentReaderApplication : Application() {

    lateinit var readAloud: ReadAloudHost
        private set

    override fun onCreate() {
        super.onCreate()
        // The secret store needs a Context; every other platform gets one without this.
        SecretsAndroid.init(this)
        readAloud = ReadAloudHost(this)
    }

    override fun onTerminate() {
        readAloud.close()
        super.onTerminate()
    }
}
