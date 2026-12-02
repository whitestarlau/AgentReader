package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.newUuid
import com.agentreader.mobile.sync.DocPort
import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.sync.SyncEngine
import com.agentreader.mobile.sync.SyncStore
import com.agentreader.mobile.sync.createWebDavBackend

/** What the sync screen shows. */
sealed interface SyncUiState {
    data object Idle : SyncUiState
    data object Running : SyncUiState
    data class Done(
        val pushed: Int,
        val pulled: Int,
        val deleted: Int,
        val conflicts: List<String>,
    ) : SyncUiState
    data class Failed(val message: String) : SyncUiState
}

data class SyncConfig(val endpoint: String, val user: String, val password: String, val root: String)

/**
 * Owns the sync run for the app: reads/writes the connection settings, builds the WebDAV engine
 * on demand, and exposes one observable state for the screen.
 */
class SyncController(
    private val library: Library,
    private val settings: SettingsFile,
    private val store: SyncStore,
) {
    var state by mutableStateOf<SyncUiState>(SyncUiState.Idle)
        private set

    fun config(): SyncConfig {
        val values = settings.readValues()
        return SyncConfig(
            endpoint = values["syncEndpoint"].orEmpty(),
            user = values["syncUser"].orEmpty(),
            password = values["syncPassword"].orEmpty(),
            root = values["syncRoot"].orEmpty().ifEmpty { "AgentReader" },
        )
    }

    suspend fun sync(endpoint: String, user: String, password: String, root: String) {
        state = SyncUiState.Running
        try {
            val values = settings.readValues().toMutableMap()
            values["syncEndpoint"] = endpoint.trim().trimEnd('/')
            values["syncUser"] = user
            values["syncPassword"] = password
            values["syncRoot"] = root.trim().ifEmpty { "AgentReader" }
            val deviceId = values["syncDeviceId"] ?: newUuid()
            values["syncDeviceId"] = deviceId
            settings.writeValues(values)

            val backend = createWebDavBackend(
                endpoint = values.getValue("syncEndpoint") + "/",
                root = values.getValue("syncRoot"),
                username = user,
                password = password,
            )
            val engine = SyncEngine(
                backend = backend,
                library = library,
                port = DocPort(),
                settings = settings,
                store = store,
                clock = HlcClock(deviceId),
            )
            val report = engine.sync()
            val conflicts = buildList {
                for (conflict in report.settingsConflicts) add("设置 ${conflict.key}：${conflict.reason}")
                for (conflict in report.docConflicts) add("${conflict.kind.name.lowercase()} ${conflict.key.take(8)}")
            }
            state = SyncUiState.Done(report.pushedDocs, report.pulledDocs, report.deletedDocs, conflicts)
        } catch (t: Throwable) {
            state = SyncUiState.Failed(t.message ?: "同步失败")
        }
    }

    fun reset() {
        state = SyncUiState.Idle
    }
}
