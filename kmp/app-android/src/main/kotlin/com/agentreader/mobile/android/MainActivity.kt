package com.agentreader.mobile.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.sync.SyncStore
import com.agentreader.mobile.ui.AgentReaderApp
import com.agentreader.mobile.ui.ReaderAppState
import com.agentreader.mobile.ui.SyncController
import com.agentreader.mobile.ui.toKiteLayout
import com.agentreader.mobile.ui.rememberReaderAppState
import java.io.File

class MainActivity : ComponentActivity() {

    /** A document handed over by "open with" / "share to", consumed once by the UI. */
    private var incoming by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge to edge on every supported Android version: the Compose surface paints behind the
        // status and navigation bars. Android 15+ forces this for targetSdk 35+ anyway; asking for it
        // explicitly keeps Android 10–14 looking the same instead of tinting the bars dark.
        enableEdgeToEdge()
        // Three-button navigation: without this the system paints a translucent scrim over the
        // navigation bar, which is the grey band edge-to-edge is supposed to remove. The icons are
        // switched to dark by ArSystemBarStyle, so the contrast is still there without the scrim.
        window.isNavigationBarContrastEnforced = false
        incoming = incomingDocument(intent)

        // Same on-disk library shape as the desktop app, rooted in the app's private files dir.
        val libraryRoot = File(filesDir, "library").absolutePath
        val engine = DocumentEngine(Library(libraryRoot))

        val base = filesDir.absolutePath
        val settingsFile = SettingsFile("$base/settings.json", "$base/settings-stamps.json")
        val secrets = com.agentreader.mobile.secrets.createSecretStore("agentreader", base)
        // Older builds kept the keys in settings.json; move them on first launch.
        com.agentreader.mobile.sync.SecretMigration.migrate(settingsFile, secrets)
        val syncController = SyncController(
            library = engine.library,
            settings = settingsFile,
            store = SyncStore("$base/sync"),
            secrets = secrets,
        )
        val aiConfig: () -> com.agentreader.mobile.ai.AiConfig? = {
            val values = settingsFile.readValues()
            val url = values["aiBaseUrl"].orEmpty()
            if (url.isBlank()) {
                null
            } else {
                com.agentreader.mobile.ai.AiConfig(
                    baseUrl = url,
                    apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.AI_API_KEY).orEmpty(),
                    model = values["aiModel"].orEmpty().ifEmpty { "gpt-4o-mini" },
                    api = values["aiApi"].orEmpty().ifEmpty { "openai" },
                )
            }
        }

        val webSearchConfig: () -> com.agentreader.mobile.ai.WebSearchConfig? = {
            val values = settingsFile.readValues()
            if (values["webSearchEnabled"] != "1") {
                null
            } else {
                com.agentreader.mobile.ai.WebSearchConfig(
                    backend = values["webSearchBackend"].orEmpty().ifEmpty { "duckduckgo" },
                    apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.WEB_SEARCH_API_KEY).orEmpty(),
                    maxResults = values["webSearchMaxResults"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5,
                )
            }
        }

        setContent {
            val state = rememberReaderAppState(engine)
            // Read-aloud belongs to the application, not to this screen: it keeps speaking with the
            // screen off, and the foreground service keeps the process alive to do it.
            val readAloud = remember { (application as AgentReaderApplication).readAloud }
            readAloud.applyPreferences(
                rate = com.agentreader.mobile.ui.ReadAloudPreference.rate(settingsFile),
                engineMode = com.agentreader.mobile.ui.ReadAloudPreference.mode(settingsFile),
                systemVoiceId = com.agentreader.mobile.ui.ReadAloudPreference.systemVoice(settingsFile),
            )
            readAloud.applyOnlineConfig {
                com.agentreader.mobile.tts.OpenAiTtsConfig(
                    baseUrl = com.agentreader.mobile.ui.ReadAloudPreference.baseUrl(settingsFile),
                    apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY).orEmpty(),
                    model = com.agentreader.mobile.ui.ReadAloudPreference.model(settingsFile),
                    voice = com.agentreader.mobile.ui.ReadAloudPreference.voice(settingsFile),
                )
            }
            readAloud.applyEdgeConfig {
                com.agentreader.mobile.tts.EdgeTtsConfig(
                    voice = com.agentreader.mobile.ui.ReadAloudPreference.edgeVoice(settingsFile),
                    enabled = com.agentreader.mobile.ui.ReadAloudPreference.edgeEnabled(settingsFile),
                )
            }
            val context = LocalContext.current
            val launcher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri: Uri? ->
                if (uri != null) importFromUri(context, uri, state)
            }
            var pendingExport by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("*/*"),
            ) { uri: Uri? ->
                val pending = pendingExport
                if (uri != null && pending != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(pending.second) }
                }
                pendingExport = null
            }
            LaunchedEffect(incoming) {
                val uri = incoming ?: return@LaunchedEffect
                incoming = null
                importFromUri(context, uri, state)
            }
            val commands = remember { com.agentreader.mobile.ui.ReaderCommands() }
            // System back is handled in common code (AgentReaderApp), next to the state it walks
            // through: the reader's document, the settings subpage, the shelf tab.
            AgentReaderApp(
                state = state,
                commands = commands,
                onPickFile = { launcher.launch(arrayOf("application/pdf", "application/epub+zip")) },
                syncController = syncController,
                aiSettings = com.agentreader.mobile.ui.AiSettingsController(settingsFile, secrets),
                aiConfig = aiConfig,
                webSearchConfig = webSearchConfig,
                saveFile = { name, _, bytes ->
                    pendingExport = name to bytes
                    exportLauncher.launch(name)
                },
                initialLayout = com.agentreader.mobile.ui.ReaderLayoutPreference
                    .read(settingsFile)
                    .toKiteLayout(),
                onLayoutChanged = { mode ->
                    com.agentreader.mobile.ui.ReaderLayoutPreference.write(settingsFile, mode)
                },
                ttsSettings = settingsFile,
                appearanceSettings = settingsFile,
                onlineTtsKeyProvider = { secrets.get(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY).orEmpty() },
                onOnlineTtsKeyChange = { key ->
                    secrets.put(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY, key)
                },
                readAloudController = readAloud.controller,
                readAloudSystemVoice = readAloud.systemVoice,
                onReadAloudActiveChanged = { active ->
                    if (active) {
                        ensureNotificationPermission()
                        ReadAloudService.start(this)
                    } else {
                        ReadAloudService.stop(this)
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incomingDocument(intent)?.let { incoming = it }
    }

    /** API 33+ needs an explicit grant before a foreground service may show its notification. */
    private fun ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val granted = checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) return
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }
}

private fun incomingDocument(intent: Intent?): Uri? = when (intent?.action) {
    Intent.ACTION_VIEW -> intent.data
    Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
    else -> null
}

/**
 * Copies the picked document into the cache and lets the engine stream it into the library.
 * A phone picker can hand over a 400 MB scan, so the bytes never go through memory in one piece.
 */
private fun importFromUri(context: Context, uri: Uri, state: ReaderAppState) {
    val resolver = context.contentResolver
    val name = displayName(context, uri) ?: uri.lastPathSegment ?: "document.pdf"
    val temp = File(context.cacheDir, "import-${System.currentTimeMillis()}-${name.substringAfterLast('/')}")
    val copied = runCatching {
        resolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
    }.isSuccess && temp.length() > 0
    if (!copied) {
        runCatching { temp.delete() }
        return
    }
    state.importPath(name, temp.absolutePath, deleteSource = true)
}

private fun displayName(context: Context, uri: Uri): String? {
    if (uri.scheme != "content") return uri.lastPathSegment
    return context.contentResolver
        .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
}
