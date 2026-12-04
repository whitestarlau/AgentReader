package com.agentreader.mobile.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.window.MenuBar
import com.agentreader.mobile.ui.ReaderCommands
import com.agentreader.mobile.ui.ReaderLayoutMode
import com.agentreader.mobile.ui.ReaderLayoutPreference
import com.agentreader.mobile.ui.ReaderPanelKind
import com.agentreader.mobile.ui.toKiteLayout
import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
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
import com.agentreader.mobile.tts.CommandLineTtsEngine
import com.agentreader.mobile.ui.AgentReaderApp
import com.agentreader.mobile.ui.AiSettingsController
import com.agentreader.mobile.ui.ReaderAppState
import com.agentreader.mobile.ui.SyncController
import com.agentreader.mobile.ui.SyncUiState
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
    warnIfReadOnly(dataDir)
    if (args.contains("--speak-check")) {
        exitProcess(speakCheck())
    }
    if (args.contains(SELF_CHECK)) {
        exitProcess(selfCheck(dataDir))
    }
    if (args.contains("--sync-once")) {
        exitProcess(syncOnce(dataDir))
    }
    args.indexOf("--fetch").takeIf { it >= 0 }?.let { index ->
        val id = args.getOrNull(index + 1).orEmpty()
        exitProcess(fetchOriginal(dataDir, id))
    }
    args.indexOf("--render").takeIf { it >= 0 }?.let { index ->
        val out = Paths.get(args.getOrNull(index + 1) ?: "shelf.png")
        fun option(name: String): String? =
            args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
        exitProcess(
            renderToPng(
                dataDir = dataDir,
                out = out,
                docIndex = option("--doc")?.toIntOrNull(),
                layout = option("--layout"),
                panel = option("--panel"),
                pages = option("--pages")?.toIntOrNull(),
            ),
        )
    }
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settingsFile = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val secrets = com.agentreader.mobile.secrets.createSecretStore("agentreader", dataDir.toString())
    // Older builds kept the keys in settings.json; move them on first launch.
    com.agentreader.mobile.sync.SecretMigration.migrate(settingsFile, secrets)
    val syncController = SyncController(
        library = library,
        settings = settingsFile,
        store = SyncStore(dataDir.resolve("sync").toString()),
        secrets = secrets,
    )
    val aiSettings = AiSettingsController(settingsFile, secrets)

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
                apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.AI_API_KEY).orEmpty(),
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
                apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.WEB_SEARCH_API_KEY).orEmpty(),
                maxResults = values["webSearchMaxResults"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5,
            )
        }
    }

    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 880.dp))
        val state = rememberReaderAppState(engine)
        val scope = rememberCoroutineScope()
        val commands = remember { ReaderCommands() }
        val rememberedLayout = remember { ReaderLayoutPreference.read(settingsFile) }
        var aboutOpen by remember { mutableStateOf(false) }
        var dropError by remember { mutableStateOf<String?>(null) }

        val importFile: () -> Unit = {
            scope.launch { pickFile(null)?.let { (name, path) -> state.importPath(name, path) } }
        }

        // A file dropped anywhere on the window is imported; Finder/Explorer hand us AWT file lists.
        val installDropTarget: (java.awt.Component) -> Unit = { component ->
            runCatching {
                component.dropTarget = DropTarget(
                    component,
                    DnDConstants.ACTION_COPY,
                    object : DropTargetAdapter() {
                        override fun drop(event: DropTargetDropEvent) {
                            event.acceptDrop(DnDConstants.ACTION_COPY)
                            val files = runCatching {
                                @Suppress("UNCHECKED_CAST")
                                (event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>)
                            }.getOrNull().orEmpty()
                            event.dropComplete(files.isNotEmpty())
                            val first = files.firstOrNull() ?: return
                            if (first.isFile) {
                                scope.launch { state.importPath(first.name, first.absolutePath) }
                            } else {
                                dropError = "只能拖入文件：${first.name}"
                            }
                        }
                    },
                    true,
                )
            }
        }

        val handleKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { event ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else {
                val command = event.isMetaPressed || event.isCtrlPressed
                when {
                    command && event.key == Key.O -> { importFile(); true }
                    command && event.key == Key.F -> { commands.openPanel(ReaderPanelKind.Search); true }
                    command && event.key == Key.T -> { commands.openPanel(ReaderPanelKind.Toc); true }
                    command && (event.key == Key.One || event.key == Key.NumPad1) -> {
                        commands.chooseLayout(ReaderLayoutMode.Paged); true
                    }
                    command && (event.key == Key.Two || event.key == Key.NumPad2) -> {
                        commands.chooseLayout(ReaderLayoutMode.Spread); true
                    }
                    command && (event.key == Key.Three || event.key == Key.NumPad3) -> {
                        commands.chooseLayout(ReaderLayoutMode.Continuous); true
                    }
                    event.key == Key.Escape -> { commands.escape(); true }
                    event.key == Key.DirectionRight || event.key == Key.PageDown -> {
                        commands.turnPage(1); true
                    }
                    event.key == Key.DirectionLeft || event.key == Key.PageUp -> {
                        commands.turnPage(-1); true
                    }
                    else -> false
                }
            }
        }

        Window(
            onCloseRequest = { exitProcess(0) },
            title = state.opened?.meta?.displayTitle()?.let { "$it — AgentReader" } ?: "AgentReader",
            state = windowState,
            onPreviewKeyEvent = handleKey,
        ) {
            LaunchedEffect(window) { installDropTarget(window) }
            LaunchedEffect(openPath) {
                val file = openPath?.let { runCatching { File(it) }.getOrNull() } ?: return@LaunchedEffect
                if (file.isFile) state.importPath(file.name, file.absolutePath)
            }

            MenuBar {
                Menu("文件", mnemonic = 'F') {
                    Item("导入文档…", shortcut = KeyShortcut(Key.O, meta = true), onClick = importFile)
                    Separator()
                    Item(
                        "返回书架",
                        shortcut = KeyShortcut(Key.W, meta = true),
                        enabled = state.opened != null,
                    ) { state.backToShelf() }
                    Separator()
                    Item("退出", shortcut = KeyShortcut(Key.Q, meta = true)) { exitProcess(0) }
                }
                Menu("视图", mnemonic = 'V') {
                    Item(
                        "目录",
                        shortcut = KeyShortcut(Key.T, meta = true),
                        enabled = commands.hasDocument,
                    ) { commands.openPanel(ReaderPanelKind.Toc) }
                    Item(
                        "搜索全文",
                        shortcut = KeyShortcut(Key.F, meta = true),
                        enabled = commands.hasDocument,
                    ) { commands.openPanel(ReaderPanelKind.Search) }
                    Item("标注列表", enabled = commands.hasDocument) {
                        commands.openPanel(ReaderPanelKind.Annotations)
                    }
                    Separator()
                    RadioButtonItem(
                        "单页翻页",
                        selected = commands.layout == ReaderLayoutMode.Paged,
                        enabled = commands.hasDocument,
                        onClick = { commands.chooseLayout(ReaderLayoutMode.Paged) },
                    )
                    RadioButtonItem(
                        "双页对开",
                        selected = commands.layout == ReaderLayoutMode.Spread,
                        enabled = commands.hasDocument,
                        onClick = { commands.chooseLayout(ReaderLayoutMode.Spread) },
                    )
                    RadioButtonItem(
                        "连续滚动",
                        selected = commands.layout == ReaderLayoutMode.Continuous,
                        enabled = commands.hasDocument,
                        onClick = { commands.chooseLayout(ReaderLayoutMode.Continuous) },
                    )
                }
                Menu("帮助", mnemonic = 'H') {
                    Item("关于 AgentReader") { aboutOpen = true }
                }
            }

            AgentReaderApp(
                state = state,
                syncController = syncController,
                aiSettings = aiSettings,
                aiConfig = aiConfig,
                webSearchConfig = webSearchConfig,
                initialLayout = rememberedLayout.toKiteLayout(),
                commands = commands,
                onLayoutChanged = { mode ->
                    ReaderLayoutPreference.write(settingsFile, mode)
                },
                ttsEngineFactory = { CommandLineTtsEngine() },
                ttsExtraEngines = {
                    listOf(
                        com.agentreader.mobile.tts.createOpenAiTtsEngine(
                            config = {
                                com.agentreader.mobile.tts.OpenAiTtsConfig(
                                    baseUrl = com.agentreader.mobile.ui.ReadAloudPreference.baseUrl(settingsFile),
                                    apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY).orEmpty(),
                                    model = com.agentreader.mobile.ui.ReadAloudPreference.model(settingsFile),
                                    voice = com.agentreader.mobile.ui.ReadAloudPreference.voice(settingsFile),
                                )
                            },
                            cacheDirectory = dataDir.resolve("tts-cache").toString(),
                        ),
                    )
                },
                onlineTtsKeyProvider = {
                    secrets.get(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY).orEmpty()
                },
                onOnlineTtsKeyChange = { key ->
                    secrets.put(com.agentreader.mobile.secrets.SecretKeys.TTS_API_KEY, key)
                },
                ttsSettings = settingsFile,
                appearanceSettings = settingsFile,
                onPickFile = importFile,
                saveFile = { name, _, bytes -> saveFile(window, name, bytes) },
            )

            if (aboutOpen) {
                AlertDialog(
                    onDismissRequest = { aboutOpen = false },
                    title = { Text("AgentReader") },
                    text = {
                        Text(
                            "Kotlin Multiplatform 桌面版 1.0.0\n" +
                                "（与 Electron 版 0.4 共用同一份 library/settings/sync 文件）\n\n" +
                                "书库：$dataDir\n" +
                                "macOS 包的 bundle 版本必须以 1 开头，所以这里与产品线 0.4 不同号。",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { aboutOpen = false }) { Text("好") }
                    },
                )
            }

            dropError?.let { message ->
                AlertDialog(
                    onDismissRequest = { dropError = null },
                    title = { Text("导入失败") },
                    text = { Text(message) },
                    confirmButton = { TextButton(onClick = { dropError = null }) { Text("好") } },
                )
            }
        }
    }
}

/**
 * Renders the real UI off-screen into a PNG. Compose Desktop draws through Skia, so the result is
 * the same pixels the window shows — useful on machines where screen capture is not permitted.
 */
private fun renderToPng(
    dataDir: Path,
    out: Path,
    docIndex: Int?,
    layout: String? = null,
    panel: String? = null,
    pages: Int? = null,
): Int {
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
    // The harness drives the same command bus the menu bar and keyboard use, so a screenshot here
    // also proves the commands reach the reader.
    val commands = ReaderCommands()
    val scene = ImageComposeScene(width = 1000, height = 1400, density = Density(2f)) {
        MaterialTheme {
            AgentReaderApp(
                state = state,
                syncController = null,
                aiSettings = null,
                initialLayout = ReaderLayoutPreference.read(settings).toKiteLayout(),
                commands = commands,
                onPickFile = {},
            )
        }
    }
    // Covers and document opens are async: draw a few frames so the state settles.
    var image: org.jetbrains.skia.Image? = null
    repeat(8) {
        image = scene.render(it * 100_000_000L)
        Thread.sleep(120)
    }
    layout?.let { mode ->
        commands.chooseLayout(
            when (mode) {
                "paged", "single" -> ReaderLayoutMode.Paged
                "spread", "double" -> ReaderLayoutMode.Spread
                else -> ReaderLayoutMode.Continuous
            },
        )
    }
    panel?.let { kind ->
        commands.openPanel(
            when (kind) {
                "toc" -> ReaderPanelKind.Toc
                "annotations" -> ReaderPanelKind.Annotations
                "rect" -> ReaderPanelKind.Rect
                else -> ReaderPanelKind.Search
            },
        )
    }
    pages?.let { commands.turnPage(it) }
    if (layout != null || panel != null || pages != null) {
        repeat(8) {
            image = scene.render((8 + it) * 100_000_000L)
            Thread.sleep(150)
        }
    }
    val bytes = image?.encodeToData()?.bytes ?: return 1
    out.parent?.toFile()?.mkdirs()
    Files.write(out, bytes)
    scene.close()
    println("wrote $out (${bytes.size} bytes)")
    return 0
}

/**
 * Runs one WebDAV sync and prints the report. Handy for cron jobs, and it is the headless path
 * the desktop settings screen uses, so a failure here is a real sync failure.
 */
private fun syncOnce(dataDir: Path): Int {
    val library = Library(dataDir.resolve("library").toString())
    val settings = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val secrets = com.agentreader.mobile.secrets.createSecretStore("agentreader", dataDir.toString())
    val controller = SyncController(
        library = library,
        settings = settings,
        store = SyncStore(dataDir.resolve("sync").toString()),
        secrets = secrets,
    )
    val config = controller.config()
    if (config.endpoint.isBlank()) {
        println("no sync endpoint in ${dataDir.resolve("settings.json")}")
        return 2
    }
    println("syncing ${library.list().size} local documents with ${config.endpoint} (root ${config.root})")
    runBlocking { controller.sync(config.endpoint, config.user, config.password, config.root, config.books) }
    return when (val state = controller.state) {
        is SyncUiState.Done -> {
            println("pushed=${state.pushed} pulled=${state.pulled} deleted=${state.deleted} books=${state.booksUploaded}")
            for (conflict in state.settingsConflicts) println("settings conflict: ${conflict.key}")
            for (conflict in state.docConflicts) println("doc conflict: $conflict")
            for (problem in state.bookProblems) println("book problem: $problem")
            println("SYNC: ok")
            0
        }
        is SyncUiState.Failed -> {
            println("SYNC failed: ${state.message}")
            1
        }
        else -> {
            println("SYNC: unexpected state $state")
            1
        }
    }
}

/**
 * Exercises the read-aloud path without a GUI: split a real paragraph, ask the engine to speak one
 * sentence, and report how long it took. Run it on each desktop OS to check the voice is wired.
 */
private fun speakCheck(): Int = runBlocking {
    val sample = "伯克希尔·哈撒韦的每股账面价值在 2016 年增长了 10.7%。这是一句用于测试朗读的话。"
    val segments = com.agentreader.mobile.tts.splitSentences(sample)
    println("segments: ${segments.map { it.text }}")
    val engine = CommandLineTtsEngine()
    if (!engine.isAvailable()) {
        println("SPEAK-CHECK: no command-line voice on this machine")
        return@runBlocking 2
    }
    val chain = com.agentreader.mobile.tts.TtsChain(listOf(engine))
    val started = System.currentTimeMillis()
    val outcome = chain.speak(com.agentreader.mobile.tts.SpeakRequest(segments.first().text, rate = 1.3f))
    val elapsed = System.currentTimeMillis() - started
    println("SPEAK-CHECK: $outcome in ${elapsed} ms via ${chain.lastGood}")
    engine.close()
    if (outcome is com.agentreader.mobile.tts.SpeakOutcome.Spoken) 0 else 1
}

/**
 * Downloads one original ahead of time ("I am about to get on a plane"). It uses exactly the path
 * the reader uses when a cloud-only book is opened, so it doubles as a check of that path.
 */
private fun fetchOriginal(dataDir: Path, docId: String): Int {
    val library = Library(dataDir.resolve("library").toString())
    val settings = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    val secrets = com.agentreader.mobile.secrets.createSecretStore("agentreader", dataDir.toString())
    val controller = SyncController(
        library = library,
        settings = settings,
        store = SyncStore(dataDir.resolve("sync").toString()),
        secrets = secrets,
    )
    val target = library.meta(docId)?.id
        ?: library.meta(docId.take(8))?.id
        ?: library.list().firstOrNull { it.id.startsWith(docId) }?.id
        ?: library.list().firstOrNull { it.displayTitle().contains(docId) }?.id
    if (target == null) {
        println("no document matches $docId")
        return 2
    }
    println("fetching ${library.meta(target)?.displayTitle()} (${target})")
    val ok = runBlocking { controller.downloadOriginal(target) }
    println(if (ok) "FETCH: ok (${library.sizeOf(target)} bytes)" else "FETCH failed: ${controller.lastBookProblem ?: "未知原因"}")
    return if (ok) 0 else 1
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
 * Says why saving will fail, instead of leaving the user with an error banner later.
 *
 * The app still starts: reading a library never needs write access, and refusing to open a book
 * because progress cannot be saved would be worse than the failure it prevents.
 */
private fun warnIfReadOnly(dataDir: Path) {
    val probe = dataDir.resolve(".write-probe")
    val writable = runCatching {
        java.nio.file.Files.createDirectories(dataDir)
        java.nio.file.Files.write(probe, ByteArray(0))
        java.nio.file.Files.deleteIfExists(probe)
        true
    }.getOrDefault(false)
    if (!writable) {
        System.err.println(
            "\n[AgentReader] 书库目录不可写：$dataDir\n" +
                "  书能打开、能读，但进度/标注/设置保存会失败。\n" +
                "  指定一个可写目录即可：AGENTREADER_DATA_DIR=/path/to/data 再启动；\n" +
                "  或者直接跑 ./run.sh（它会自动挑一个可写目录）。\n",
        )
    }
}

/**
 * `{userData}` — the same directory the Electron build uses, so the shelf is shared:
 * macOS `~/Library/Application Support/AgentReader`, Windows `%APPDATA%\AgentReader`,
 * Linux `~/.config/AgentReader`. `AGENTREADER_DATA_DIR` overrides it for tests.
 */
fun dataDir(): Path {
    System.getenv("AGENTREADER_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { return Paths.get(it) }
    // `HOME` before `user.home`: the dev harness sets AGENTREADER_DEV_HOME (which becomes
    // -Duser.home) only to redirect Skiko's cache, and the library must not move with it.
    val home = System.getenv("HOME") ?: System.getProperty("user.home") ?: "."
    val os = System.getProperty("os.name").orEmpty().lowercase()
    return when {
        os.contains("mac") -> Paths.get(home, "Library", "Application Support", "AgentReader")
        os.contains("win") -> Paths.get(System.getenv("APPDATA") ?: "$home\\AppData\\Roaming", "AgentReader")
        else -> Paths.get(System.getenv("XDG_CONFIG_HOME") ?: "$home/.config", "AgentReader")
    }
}

/** PDF/EPUB chooser; AWT's FileDialog because it is the native dialog on all three desktops. */
private suspend fun pickFile(parent: Frame?): Pair<String, String>? = withContext(Dispatchers.IO) {
    val dialog = FileDialog(parent, "打开文档", FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.endsWith(".pdf", true) || name.endsWith(".epub", true) }
        isVisible = true
    }
    val directory = dialog.directory ?: return@withContext null
    val name = dialog.file ?: return@withContext null
    val file = File(directory, name)
    file.takeIf { it.isFile }?.let { it.name to it.absolutePath }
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
