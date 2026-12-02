package com.agentreader.mobile.sync

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createSyncHttpClient(): HttpClient = HttpClient(Darwin) { expectSuccess = false }
