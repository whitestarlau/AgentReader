package com.agentreader.mobile.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

internal actual fun createChatHttpClient(): HttpClient = HttpClient(OkHttp) { expectSuccess = false }
