package com.agentreader.mobile.tts

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createTtsHttpClient(): HttpClient = HttpClient(Darwin) {
    expectSuccess = false
}
