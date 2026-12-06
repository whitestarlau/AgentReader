package com.agentreader.mobile.tts

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin

internal actual fun createTtsHttpClient(): HttpClient = HttpClient(Darwin) {
    expectSuccess = false
    // Edge 朗读走 WebSocket；给每个平台的客户端装上插件，引擎就不用自己造连接。
    install(io.ktor.client.plugins.websocket.WebSockets)
}
