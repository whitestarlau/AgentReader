package com.agentreader.mobile.tts

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

internal actual fun createTtsHttpClient(): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
}
