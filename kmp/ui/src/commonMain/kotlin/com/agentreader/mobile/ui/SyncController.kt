package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.engine.newUuid
import com.agentreader.mobile.secrets.InMemorySecretStore
import com.agentreader.mobile.secrets.SecretKeys
import com.agentreader.mobile.secrets.SecretStore
import com.agentreader.mobile.sync.BookTransfer
import com.agentreader.mobile.sync.DocPort
import com.agentreader.mobile.sync.HlcClock
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.sync.SyncEngine
import com.agentreader.mobile.sync.SyncStore
import com.agentreader.mobile.sync.TransferResult
import com.agentreader.mobile.sync.createWebDavBackend

/** What the sync screen shows. */
sealed interface SyncUiState {
    data object Idle : SyncUiState
    data object Running : SyncUiState
    data class Done(
        val pushed: Int,
        val pulled: Int,
        val deleted: Int,
        val settingsConflicts: List<com.agentreader.mobile.sync.SettingsConflict>,
        val docConflicts: List<String>,
        val booksUploaded: Boolean,
        /** Originals that were skipped (too large) or failed, already human-readable. */
        val bookProblems: List<String> = emptyList(),
    ) : SyncUiState
    data class Failed(val message: String) : SyncUiState
}

data class SyncConfig(
    val endpoint: String,
    val user: String,
    val password: String,
    val root: String,
    val books: Boolean,
)

/**
 * Owns the sync run for the app: reads/writes the connection settings, builds the WebDAV engine
 * on demand, and exposes one observable state for the screen.
 */
class SyncController(
    private val library: Library,
    private val settings: SettingsFile,
    private val store: SyncStore,
    /** The WebDAV password lives in the keystore, not in settings.json. */
    private val secrets: SecretStore = InMemorySecretStore(),
) {
    var state by mutableStateOf<SyncUiState>(SyncUiState.Idle)
        private set

    fun config(): SyncConfig {
        val values = settings.readValues()
        return SyncConfig(
            endpoint = values["syncEndpoint"].orEmpty(),
            user = values["syncUser"].orEmpty(),
            password = secrets.get(SecretKeys.SYNC_PASSWORD).orEmpty(),
            root = values["syncRoot"].orEmpty().ifEmpty { "AgentReader" },
            books = values["syncBooks"] == "1",
        )
    }

    suspend fun sync(endpoint: String, user: String, password: String, root: String, books: Boolean) {
        state = SyncUiState.Running
        try {
            val values = settings.readValues().toMutableMap()
            values["syncEndpoint"] = endpoint.trim().trimEnd('/')
            values["syncUser"] = user

            values["syncRoot"] = root.trim().ifEmpty { "AgentReader" }
            values["syncBooks"] = if (books) "1" else "0"
            val deviceId = values["syncDeviceId"] ?: newUuid()
            values["syncDeviceId"] = deviceId
            settings.writeValuesChanging(values, HlcClock(deviceId))
            secrets.put(SecretKeys.SYNC_PASSWORD, password)
            // Older builds wrote the password into settings.json; never keep a second copy.
            val cleaned = settings.readValues().filterKeys { !SecretKeys.isSecret(it) }
            if (cleaned.size != settings.readValues().size) settings.writeValues(cleaned)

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
                uploadBooks = books,
            )
            val report = engine.sync()
            val docConflicts = report.docConflicts.map { "${it.kind.name.lowercase()} ${it.key.take(8)}" }
            state = SyncUiState.Done(
                pushed = report.pushedDocs,
                pulled = report.pulledDocs,
                deleted = report.deletedDocs,
                settingsConflicts = report.settingsConflicts,
                docConflicts = docConflicts,
                booksUploaded = books,
                bookProblems = report.bookProblems,
            )
        } catch (t: Throwable) {
            state = SyncUiState.Failed(t.message ?: "同步失败")
        }
    }

    fun reset() {
        state = SyncUiState.Idle
    }

    /**
     * Pulls a cloud-only original; called before opening a book whose bytes are missing.
     * Returns false when the book is not on the remote or cannot be verified, so the reader can
     * show "打不开" instead of a blank page.
     */
    suspend fun downloadOriginal(docId: String): Boolean {
        val config = config()
        if (config.endpoint.isBlank()) return false
        return runCatching {
            BookTransfer(createWebDavBackend(config.endpoint + "/", config.root, config.user, config.password), library)
                .download(docId)
                .also { result ->
                    if (result is TransferResult.Skipped || result is TransferResult.Failed) {
                        lastBookProblem = (result as? TransferResult.Skipped)?.reason
                            ?: (result as TransferResult.Failed).reason
                    }
                }
                .ok
        }.getOrDefault(false)
    }

    /** The most recent original-file problem, for the error banner. */
    var lastBookProblem: String? = null
        private set

    /** Applies the user's choice for one settings conflict, stamped now, so the next sync keeps it. */
    fun resolveSetting(conflict: com.agentreader.mobile.sync.SettingsConflict, keepLocal: Boolean) {
        val chosen = if (keepLocal) conflict.local else conflict.remote
        val values = settings.readValues().toMutableMap()
        val stamps = settings.readStamps().toMutableMap()
        if (chosen == null) values.remove(conflict.key) else values[conflict.key] = chosen
        val deviceId = values["syncDeviceId"] ?: "local"
        stamps[conflict.key] = HlcClock(deviceId).next()
        settings.writeValues(values)
        settings.writeStamps(stamps)
        state = SyncUiState.Idle
    }
}
