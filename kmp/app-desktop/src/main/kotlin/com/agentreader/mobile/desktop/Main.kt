package com.agentreader.mobile.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.ImageComposeScene
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.sync.SyncStore
import com.agentreader.mobile.ui.AgentReaderApp
import com.agentreader.mobile.ui.AiSettingsController
import com.agentreader.mobile.ui.ReaderAppState
import com.agentreader.mobile.ui.SyncController
import com.agentreader.mobile.ui.rememberReaderAppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * Compose for Desktop host (M5). It reads and writes the very same `library/`, `settings.json`
 * and `sync/` files as the Electron build, so both can run against one installation.
 */
fun main(args: Array<String>) {
    val dataDir = dataDir()
    if (args.contains(SELF_CHECK)) {
        exitProcess(selfCheck(dataDir))
    }
    args.indexOf("--render").takeIf { it >= 0 }?.let { index ->
        val out = Paths.get(args.getOrNull(index + 1) ?: "shelf.png")
        val docIndex = args.indexOf("--doc").takeIf { it >= 0 }?.let { args.getOrNull(it + 1)?.toIntOrNull() }
        exitProcess(renderToPng(dataDir, out, docIndex))
    }
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settingsFile = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val syncController = SyncController(
        library = library,
        settings = settingsFile,
        store = SyncStore(dataDir.resolve("sync").toString()),
    )
    val aiSettings = AiSettingsController(settingsFile)

    // `--open <file>`: import (dedup by content hash) and show a document straight away.
    val openPath = args.indexOf("--open").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

    val aiConfig: () -> AiConfig? = {
        val values = settingsFile.readValues()
        val url = values["aiBaseUrl"].orEmpty()
        if (url.isBlank()) {
            null
        } else {
            AiConfig(
                baseUrl = url,
                apiKey = values["aiApiKey"].orEmpty(),
                model = values["aiModel"].orEmpty().ifEmpty { "gpt-4o-mini" },
                api = values["aiApi"].orEmpty().ifEmpty { "openai" },
            )
        }
    }
    val webSearchConfig: () -> WebSearchConfig? = {
        val values = settingsFile.readValues()
        if (values["webSearchEnabled"] != "1") {
            null
        } else {
            WebSearchConfig(
                backend = values["webSearchBackend"].orEmpty().ifEmpty { "duckduckgo" },
                apiKey = values["webSearchApiKey"].orEmpty(),
                maxResults = values["webSearchMaxResults"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5,
            )
        }
    }

    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 880.dp))
        Window(
            onCloseRequest = { exitProcess(0) },
            title = "AgentReader",
            state = windowState,
        ) {
            val state = rememberReaderAppState(engine)
            val scope = rememberCoroutineScope()
            val pick: () -> Unit = {
                scope.launch { pickFile(window)?.let { (name, bytes) -> state.import(name, bytes) } }
            }
            LaunchedEffect(openPath) {
                val file = openPath?.let { runCatching { File(it) }.getOrNull() } ?: return@LaunchedEffect
                runCatching { file.name to file.readBytes() }.getOrNull()?.let { (name, bytes) ->
                    state.import(name, bytes)
                }
            }
            AgentReaderApp(
                state = state,
                syncController = syncController,
                aiSettings = aiSettings,
                aiConfig = aiConfig,
                webSearchConfig = webSearchConfig,
                initialLayout = KiteDocLayout.Continuous(Orientation.Vertical),
                onPickFile = {
                    scope.launch {
                        pickFile(window)?.let { (name, bytes) -> state.import(name, bytes) }
                    }
                },
                saveFile = { name, _, bytes -> saveFile(window, name, bytes) },
            )
        }
    }
}

/**
 * Renders the real UI off-screen into a PNG. Compose Desktop draws through Skia, so the result is
 * the same pixels the window shows — useful on machines where screen capture is not permitted.
 */
private fun renderToPng(dataDir: Path, out: Path, docIndex: Int?): Int {
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settings = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    val state = ReaderAppState(engine, scope)
    if (docIndex != null) {
        val meta = engine.list().getOrNull(docIndex) ?: run {
            println("no document at index $docIndex")
            return 1
        }
        runBlocking { state.openNow(meta.id) }
        println("opened ${meta.displayTitle()}")
    }
    val scene = ImageComposeScene(width = 1000, height = 1400, density = Density(2f)) {
        MaterialTheme {
            AgentReaderApp(
                state = state,
                syncController = null,
                aiSettings = null,
                initialLayout = KiteDocLayout.Continuous(Orientation.Vertical),
                onPickFile = {},
            )
        }
    }
    // Covers and document opens are async: draw a few frames so the state settles.
    var image: org.jetbrains.skia.Image? = null
    repeat(12) {
        image = scene.render(it * 100_000_000L)
        Thread.sleep(120)
    }
    val bytes = image?.encodeToData()?.bytes ?: return 1
    out.parent?.toFile()?.mkdirs()
    Files.write(out, bytes)
    scene.close()
    println("wrote $out (${bytes.size} bytes)")
    return 0
}

/** Read-only smoke test used by CI and by the sandboxed dev loop (`./gradlew :app-desktop:run --args=--self-check`). */
private const val SELF_CHECK = "--self-check"

/**
 * Opens the library, renders a cover and prints one page of text. It touches nothing but the
 * cover cache, so it is safe to run against a real `{userData}` directory.
 */
private fun selfCheck(dataDir: Path): Int {
    println("data dir: $dataDir")
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settings = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val values = settings.readValues()
    println("settings: ${values.size} keys, ai=${values["aiBaseUrl"].orEmpty().ifEmpty { "-" }}, sync=${values["syncEndpoint"].orEmpty().ifEmpty { "-" }}")

    val docs = engine.list()
    println("library: ${docs.size} documents")
    if (docs.isEmpty()) {
        println("SELF-CHECK: nothing to open")
        return 0
    }
    var failures = 0
    for (meta in docs) {
        val hasOriginal = library.hasOriginal(meta.id)
        println("- ${meta.id.take(8)} ${meta.displayTitle()} [${meta.ext}] pages=${meta.numPages ?: "?"} original=$hasOriginal")
        if (!hasOriginal) continue
        val opened = runCatching { engine.open(meta.id) }
        if (opened.isFailure) {
            println("    open failed: ${opened.exceptionOrNull()?.message}")
            failures++
            continue
        }
        opened.getOrThrow().use { doc ->
            val text = doc.text(io.github.yuroyami.kitepdf.core.KiteLocation(0, 0))
            val cover = doc.coverPng()
            println("    format=${doc.format} known=${doc.knownPageCount()} complete=${doc.isComplete} cover=${cover?.size ?: 0}B outline=${doc.outline().size}")
            println("    text[0..80]=${text.take(80).replace("\n", " ")}")
        }
    }
    println(if (failures == 0) "SELF-CHECK: ok" else "SELF-CHECK: $failures failures")
    return if (failures == 0) 0 else 1
}

/**
 * `{userData}` — the same directory the Electron build uses, so the shelf is shared:
 * macOS `~/Library/Application Support/AgentReader`, Windows `%APPDATA%\AgentReader`,
 * Linux `~/.config/AgentReader`. `AGENTREADER_DATA_DIR` overrides it for tests.
 */
fun dataDir(): Path {
    System.getenv("AGENTREADER_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return Paths.get(it) }
    val home = System.getProperty("user.home") ?: "."
    val os = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        os.contains("mac") -> Paths.get(home, "Library", "Application Support", "AgentReader")
        os.contains("win") -> Paths.get(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "AgentReader")
        else -> Paths.get(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "AgentReader")
    }
}

/** PDF/EPUB chooser; AWT's FileDialog because it is the native dialog on all three desktops. */
private suspend fun pickFile(parent: Frame?): Pair<String, ByteArray>? = withContext(Dispatchers.IO) {
    val dialog = FileDialog(parent, "打开文档", FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.endsWith(".pdf", true) || name.endsWith(".epub", true) }
        isVisible = true
    }
    val directory = dialog.directory ?: return@withContext null
    val name = dialog.file ?: return@withContext null
    val file = File(directory, name)
    runCatching { file.name to file.readBytes() }.getOrNull()
}

private fun saveFile(parent: Frame?, name: String, bytes: ByteArray) {
    val dialog = FileDialog(parent, "保存", FileDialog.SAVE).apply {
        file = name
        isVisible = true
    }
    val directory = dialog.directory ?: return
    val target = File(directory, dialog.file ?: return)
    runCatching {
        target.parentFile?.mkdirs()
        Files.write(target.toPath(), bytes)
    }
}
