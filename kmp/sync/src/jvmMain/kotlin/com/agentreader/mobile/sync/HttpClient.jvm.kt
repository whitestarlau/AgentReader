package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp

internal actual fun createSyncHttpClient(): HttpClient = HttpClient(OkHttp) { expectSuccess = false }
