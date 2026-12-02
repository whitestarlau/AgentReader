package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createChatHttpClient(): HttpClient = HttpClient(Darwin) { expectSuccess = false }
