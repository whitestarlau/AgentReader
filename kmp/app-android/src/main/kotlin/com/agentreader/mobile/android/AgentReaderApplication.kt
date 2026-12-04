package com.agentreader.mobile.android

import android.app.Application

/**
 * Owns the pieces that must outlive an activity: read-aloud (it keeps speaking with the screen off)
 * and the library it reads from.
 */
class AgentReaderApplication : Application() {

    lateinit var readAloud: ReadAloudHost
        private set

    override fun onCreate() {
        super.onCreate()
        readAloud = ReadAloudHost(this)
    }

    override fun onTerminate() {
        readAloud.close()
        super.onTerminate()
    }
}
