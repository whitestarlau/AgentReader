package com.agentreader.mobile.desktop

import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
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
import com.agentreader.mobile.ui.DataDirectoryInfo
import com.agentreader.mobile.ui.ArDevicePolicy
import com.agentreader.mobile.ui.ArWidth
import com.agentreader.mobile.ui.ReaderAppState
import com.agentreader.mobile.ui.SyncController
import com.agentreader.mobile.ui.SyncUiState
import com.agentreader.mobile.ui.rememberReaderAppState
import com.agentreader.mobile.ui.resolve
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
/** Flags that run without a window: they must not relocate the library behind the user's back. */
private val HEADLESS_FLAGS =
    listOf("--speak-check", "--sync-once", "--fetch", "--render", "--models", SELF_CHECK)

fun main(args: Array<String>) {
    val headless = args.any { it in HEADLESS_FLAGS }
    if (!headless) {
        // macOS names an un-bundled JVM after its main class, so `./run.sh` showed up in the Dock,
        // the app menu ("关于 MainKt") and Mission Control as "MainKt". This is the JDK's switch for
        // the application name (checked with `lsappinfo list`: the app registers as AgentReader);
        // a packaged build takes the name from Info.plist instead. Must be set before AWT creates
        // NSApplication.
        System.setProperty("apple.awt.application.name", "AgentReader")
        installTaskbarIcon()
    }
    val stored = if (headless) null else HostConfig.read()
    val choice = if (headless) DataDirectory(dataDir()) else chooseDataDirectory(chosen = stored)
    val dataDir = choice.path
    System.err.println("[AgentReader] 书库：$dataDir")
    choice.notice?.let { System.err.println("[AgentReader] $it") }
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
    args.indexOf("--models").takeIf { it >= 0 }?.let { index ->
        exitProcess(
            listModels(
                baseUrl = args.getOrNull(index + 1).orEmpty(),
                api = args.getOrNull(index + 2)?.takeIf { it in listOf("openai", "anthropic") } ?: "openai",
            ),
        )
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
                width = option("--width")?.toIntOrNull() ?: 1000,
                height = option("--height")?.toIntOrNull() ?: 1400,
                density = option("--density")?.toFloatOrNull() ?: 2f,
                device = option("--device"),
                tab = option("--tab"),
                settingsPage = option("--settings"),
                select = option("--select")?.toIntOrNull(),
                aiKey = option("--ai-key"),
                settleMillis = option("--settle")?.toLongOrNull() ?: 0L,
                palette = args.contains("--palette"),
            ),
        )
    }
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settingsFile = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    migrateLegacyAiSettings(settingsFile)
    val secrets = com.agentreader.mobile.secrets.createSecretStore("agentreader", dataDir.toString())
    // Older builds kept the keys in settings.json; move them on first launch.
    com.agentreader.mobile.sync.SecretMigration.migrate(settingsFile, secrets)
    val syncController = SyncController(
        library = library,
        settings = settingsFile,
        store = SyncStore(dataDir.resolve("sync").toString()),
        secrets = secrets,
    )
    val aiSettings = AiSettingsController(
        settingsFile,
        secrets,
        environmentKey = environmentKey(
            com.agentreader.mobile.ui.providerKeyEnv(
                settingsFile.readValues()["aiBaseUrl"].orEmpty(),
                settingsFile.readValues()["aiApi"].orEmpty().ifEmpty { "openai" },
            ),
        ),
    )

    // `--open <file>`: import (dedup by content hash) and show a document straight away.
    val openPath = args.indexOf("--open").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

    /** `--tab Settings --settings Ai` opens a page directly; also used by the screenshot harness. */
    fun arg(name: String): String? = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }

    val aiConfig: () -> AiConfig? = {
        val values = settingsFile.readValues()
        val url = values["aiBaseUrl"].orEmpty()
        if (url.isBlank()) {
            null
        } else {
            val api = values["aiApi"].orEmpty().ifEmpty { "openai" }
            AiConfig(
                baseUrl = url,
                apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.AI_API_KEY)
                    .orEmpty()
                    .ifBlank { environmentKey(com.agentreader.mobile.ui.providerKeyEnv(url, api)) },
                model = values["aiModel"].orEmpty().ifEmpty { "gpt-4o-mini" },
                api = api,
            )
        }
    }
    val webSearchConfig: () -> WebSearchConfig? = {
        val values = settingsFile.readValues()
        if (values["webSearchEnabled"] != "1") {
            null
        } else {
            val backend = values["webSearchBackend"].orEmpty().ifEmpty { "duckduckgo" }
            WebSearchConfig(
                backend = backend,
                apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.WEB_SEARCH_API_KEY)
                    .orEmpty()
                    .ifBlank { com.agentreader.mobile.ui.searchKeyEnv(backend)?.let(::environmentKey).orEmpty() },
                maxResults = values["webSearchMaxResults"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5,
            )
        }
    }

    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 880.dp))
        val state = rememberReaderAppState(engine)
        LaunchedEffect(choice) { choice.notice?.let(state::reportError) }
        val scope = rememberCoroutineScope()
        val commands = remember { ReaderCommands() }
        val appCommands = remember { com.agentreader.mobile.ui.AppCommands() }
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
                    command && event.key == Key.K -> { appCommands.togglePalette(); true }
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
            // Windows/Linux take the window icon from here. macOS ignores it and uses the bundle's
            // icns, which packaging supplies; `installTaskbarIcon()` covers a plain `gradlew run`.
            icon = appWindowIcon(),
            title = state.opened?.meta?.displayTitle()?.let { "$it — AgentReader" } ?: "AgentReader",
            state = windowState,
            onPreviewKeyEvent = handleKey,
        ) {
            LaunchedEffect(window) { installDropTarget(window) }
            // The desktop layout is pinned (see ArDevicePolicy.Desktop), so the window only needs a
            // floor that keeps three columns usable; it is never narrow enough to become a tablet.
            LaunchedEffect(window) { window.minimumSize = java.awt.Dimension(1000, 640) }
            LaunchedEffect(openPath) {
                val file = openPath?.let { runCatching { File(it) }.getOrNull() } ?: return@LaunchedEffect
                if (file.isFile) state.importPath(file.name, file.absolutePath)
            }

        // One device voice for the whole window: 设置 → 朗读 picks a voice on the same instance
        // the reader speaks through, so the choice applies without a restart.
        val desktopVoice = remember {
            CommandLineTtsEngine(
                initialVoice = com.agentreader.mobile.ui.ReadAloudPreference.systemVoice(settingsFile),
            )
        }

        var pendingDataDir by remember { mutableStateOf<Path?>(null) }
        var dataDirError by remember { mutableStateOf<String?>(null) }

        val dataDirFromEnvironment = !System.getenv("AGENTREADER_DATA_DIR").isNullOrBlank()
        val dataDirectoryInfo = remember(dataDir, stored) {
            DataDirectoryInfo(
                path = dataDir.toAbsolutePath().normalize().toString(),
                writable = isWritableDirectory(dataDir),
                source = when {
                    dataDirFromEnvironment -> "环境变量 AGENTREADER_DATA_DIR"
                    stored != null && stored.normalize() == dataDir.normalize() -> "你在设置里选的"
                    dataDir.normalize() == platformDataDir().normalize() -> "默认位置，与 Electron 版共用"
                    else -> "默认位置不可写，已退让到这里"
                },
                note = choice.notice,
                changeable = !dataDirFromEnvironment,
                customised = stored != null,
            )
        }

        val pickDataDirectory: () -> Unit = {
            scope.launch {
                val picked = chooseDirectory(window, platformDataDir())
                when {
                    picked == null -> Unit // cancelled
                    HostConfig.write(picked) -> pendingDataDir = picked
                    else -> dataDirError = "没能记住这次选择（偏好文件写不进去），目录没有切换。"
                }
            }
        }

        val resetDataDirectory: () -> Unit = {
            if (HostConfig.write(null)) {
                pendingDataDir = platformDataDir()
            } else {
                dataDirError = "没能清除已选目录（偏好文件写不进去）。"
            }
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
                    Item("命令面板", shortcut = KeyShortcut(Key.K, meta = true)) { appCommands.togglePalette() }
                    Separator()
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
                initialTab = arg("--tab"),
                initialSettingsPage = arg("--settings"),
                commands = commands,
                onLayoutChanged = { mode ->
                    if (!ReaderLayoutPreference.write(settingsFile, mode)) {
                        settingsFile.lastWriteError?.let { state.reportError("翻页方式没能保存：$it") }
                    }
                },
                ttsEngineFactory = { desktopVoice },
                readAloudSystemVoice = desktopVoice,
                ttsExtraEngines = {
                    listOf(
                        // 微软的免费朗读端点，排在付费/本机之前：中文自然，失败会自动退回。
                        com.agentreader.mobile.tts.createEdgeTtsEngine(
                            config = {
                                com.agentreader.mobile.tts.EdgeTtsConfig(
                                    voice = com.agentreader.mobile.ui.ReadAloudPreference.edgeVoice(settingsFile),
                                    enabled = com.agentreader.mobile.ui.ReadAloudPreference.edgeEnabled(settingsFile),
                                )
                            },
                            cacheDirectory = dataDir.resolve("tts-cache").toString(),
                        ),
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
                devicePolicy = ArDevicePolicy.Desktop,
                appCommands = appCommands,
                dataDirectory = dataDirectoryInfo,
                onChangeDataDirectory = pickDataDirectory,
                onResetDataDirectory = resetDataDirectory,
                onRevealDataDirectory = { revealDirectory(dataDir) },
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

            dataDirError?.let { message ->
                AlertDialog(
                    onDismissRequest = { dataDirError = null },
                    title = { Text("书库目录") },
                    text = { Text(message) },
                    confirmButton = { TextButton(onClick = { dataDirError = null }) { Text("好") } },
                )
            }

            pendingDataDir?.let { target ->
                AlertDialog(
                    onDismissRequest = { pendingDataDir = null },
                    title = { Text("切换书库目录") },
                    text = {
                        Text(
                            "下次启动使用：\n$target\n\n" +
                                "那里还没有 library/ 的话，书架一开始是空的；旧书库不会被删除，随时可以切回来。" +
                                "设置、标注、进度和同步状态都在各自的书库里，所以切换后看到的是那个目录的内容。",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingDataDir = null
                                if (!relaunchApp()) {
                                    dataDirError = "自动重启没成功，请手动退出应用再打开，新目录就会生效。"
                                }
                            },
                        ) { Text("立即重启") }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingDataDir = null }) { Text("稍后") }
                    },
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
    width: Int = 1000,
    height: Int = 1400,
    density: Float = 2f,
    device: String? = null,
    tab: String? = null,
    settingsPage: String? = null,
    select: Int? = null,
    palette: Boolean = false,
    /** Screenshot hook: pretend this is the stored key, so the "bad paste" state can be rendered. */
    aiKey: String? = null,
    /** Extra milliseconds to let network-backed screens settle before the shot. */
    settleMillis: Long = 0L,
): Int {
    // The harness draws the same composable as the window, so the device class has to be given
    // rather than inferred: `--width 2560 --density 2` is a 1280dp desktop window, while
    // `--width 1280 --density 2` is a 640dp tablet. Naming the device removes the guesswork.
    val policy = when (device?.lowercase()) {
        null, "", "width", "auto" -> ArDevicePolicy.Width
        "phone", "mobile" -> ArDevicePolicy.Fixed(ArWidth.Phone)
        "tablet", "pad" -> ArDevicePolicy.Fixed(ArWidth.Tablet)
        "desktop" -> ArDevicePolicy.Desktop
        else -> {
            println("未知的 --device $device（可选 phone / tablet / desktop / width）")
            return 2
        }
    }
    val windowWidthDp = width / density
    println(
        "device=$device layout=${policy.resolve(windowWidthDp.dp)} " +
            "window=${windowWidthDp.toInt()}x${(height / density).toInt()}dp (${width}x$height px @ ${density}x)",
    )
    val library = Library(dataDir.resolve("library").toString())
    val engine = DocumentEngine(library)
    val settings = SettingsFile(
        dataDir.resolve("settings.json").toString(),
        dataDir.resolve("settings-stamps.json").toString(),
    )
    // Same migration as the windowed path, so a screenshot shows what the app would show.
    migrateLegacyAiSettings(settings)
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
    val renderCommands = com.agentreader.mobile.ui.AppCommands().apply { if (palette) openPalette() }
    val scene = ImageComposeScene(width = width, height = height, density = Density(density)) {
        MaterialTheme {
            AgentReaderApp(
                state = state,
                syncController = null,
                // A real controller (with an in-memory key store) so 设置 → AI 对话 can be screenshotted.
                aiSettings = AiSettingsController(
                    settings,
                    com.agentreader.mobile.secrets.InMemorySecretStore().apply {
                        aiKey?.let { put(com.agentreader.mobile.secrets.SecretKeys.AI_API_KEY, it) }
                    },
                ),
                initialLayout = ReaderLayoutPreference.read(settings).toKiteLayout(),
                commands = commands,
                onPickFile = {},
                appearanceSettings = settings,
                // 朗读设置页也要有 settings.json，否则截图里只会看到「没有朗读设置」。
                ttsSettings = settings,
                devicePolicy = policy,
                initialTab = tab,
                initialSettingsPage = settingsPage,
                initialShelfSelection = select?.let { engine.list().getOrNull(it)?.id },
                appCommands = renderCommands,
                // A real engine object so the read-aloud buttons render enabled, like the app.
                ttsEngineFactory = { CommandLineTtsEngine() },
                readAloudSystemVoice = CommandLineTtsEngine(),
                // Shown so screenshots of 设置 → 本机书库 include the storage card.
                dataDirectory = DataDirectoryInfo(
                    path = dataDir.toAbsolutePath().normalize().toString(),
                    writable = isWritableDirectory(dataDir),
                    source = "默认位置，与 Electron 版共用",
                    changeable = true,
                    customised = false,
                ),
                // The harness is a host too, so it exercises the real persistence path: with a
                // read-only data directory this used to throw on the composition thread.
                onLayoutChanged = { mode -> ReaderLayoutPreference.write(settings, mode) },
                onChangeDataDirectory = {},
                onResetDataDirectory = {},
                onRevealDataDirectory = {},
            )
        }
    }
    // Covers and document opens are async: draw a few frames so the state settles.
    var image: org.jetbrains.skia.Image? = null
    if (settleMillis > 0) Thread.sleep(settleMillis)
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
        // Chat is not a ReaderPanelKind: it has its own command (the panel is a transcript, not a
        // list), so `--panel chat` goes through the same entry the menu bar uses.
        if (kind == "chat") {
            commands.toggleChat()
        } else {
            commands.openPanel(
                when (kind) {
                    "toc" -> ReaderPanelKind.Toc
                    "annotations" -> ReaderPanelKind.Annotations
                    "rect" -> ReaderPanelKind.Rect
                    else -> ReaderPanelKind.Search
                },
            )
        }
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
 * Adopts the Electron build's provider choice.
 *
 * The desktop app keeps providers in `models.json` and only the *selection* in
 * `settings.json`'s `model` (`"opencode-go/mimo-v2.6-flash"`). The KMP settings are `aiBaseUrl` /
 * `aiModel` / `aiApi`, so a user who has been running the Electron build for months opened the KMP
 * app and was told there is no AI configuration at all. Migrate once, only when nothing is set here.
 */
internal fun migrateLegacyAiSettings(settings: SettingsFile) {
    val values = settings.readValues()
    if (values["aiBaseUrl"].orEmpty().isNotBlank()) return
    val legacy = values["model"].orEmpty().trim()
    if (!legacy.contains('/')) return
    val providerId = legacy.substringBefore('/')
    val modelId = legacy.substringAfter('/').trim()
    if (modelId.isEmpty()) return
    val preset = com.agentreader.mobile.ui.providerPresetById(providerId) ?: return

    val next = values.toMutableMap()
    next["aiBaseUrl"] = preset.baseUrl
    next["aiModel"] = modelId
    next["aiApi"] = preset.api
    settings.writeValuesChanging(next, com.agentreader.mobile.sync.HlcClock(next["syncDeviceId"] ?: "local"))
    System.err.println("[AgentReader] 已按桌面版的选择配置 AI：${preset.name} / $modelId")
}

/**
 * `--models <baseUrl> [openai|anthropic]` prints what our own client sees at `/models`.
 * It exists because "the model list is wrong" is otherwise impossible to answer from a screenshot.
 */
private fun listModels(baseUrl: String, api: String): Int {
    if (baseUrl.isBlank()) {
        System.err.println("用法：--models <baseUrl> [openai|anthropic]")
        return 2
    }
    return runBlocking {
        runCatching {
            com.agentreader.mobile.ai.fetchModelIds(
                com.agentreader.mobile.ai.AiConfig(
                    baseUrl = baseUrl,
                    apiKey = environmentKey(com.agentreader.mobile.ui.providerKeyEnv(baseUrl, api)),
                    model = "",
                    api = api,
                ),
            )
        }.fold(
            onSuccess = { ids ->
                println("${ids.size} models from $baseUrl")
                ids.forEach { println("  $it") }
                0
            },
            onFailure = { failure ->
                System.err.println("读取失败：${failure.message}")
                1
            },
        )
    }
}

/** Reads an API key from the environment; the Electron app has always supported these. */
private fun environmentKey(name: String?): String =
    name?.let { System.getenv(it) }?.let { raw -> com.agentreader.mobile.ai.sanitizeApiKey(raw) }.orEmpty()

/** The directory this run ended up using, plus something to tell the user when it is not the usual one. */
internal data class DataDirectory(val path: Path, val notice: String? = null)

/**
 * Picks where this run keeps its library, so a read-only default never leaves the app unable to save.
 *
 * 1. `AGENTREADER_DATA_DIR` — an explicit choice is honoured, never relocated.
 * 2. The shared Electron `{userData}` (see [dataDir]).
 * 3. `.run-data/` next to where the app was started — the same place `run.sh` uses.
 * 4. The system temp directory, as the last resort on a machine where nothing else is writable.
 *
 * Moving to 3 or 4 seeds the new directory with a copy of the books, so the shelf is not empty on
 * the first launch there; the copy is the working set and the original library is left untouched.
 */
internal fun chooseDataDirectory(
    explicit: Path? = System.getenv("AGENTREADER_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { Paths.get(it) },
    /** The directory picked in 设置 → 本机书库, kept in the host's own preference file. */
    chosen: Path? = null,
    primary: Path = platformDataDir(),
    runtimeLocal: Path = Paths.get("").toAbsolutePath().resolve(".run-data"),
    temp: Path = Paths.get(System.getProperty("java.io.tmpdir") ?: ".", "agentreader-data"),
): DataDirectory {
    if (explicit != null) {
        return DataDirectory(explicit, if (isWritableDirectory(explicit)) null else readOnlyMessage(explicit))
    }
    // A directory the user picked by hand is normal operation, not a fallback: no copy, no banner.
    if (chosen != null && isWritableDirectory(chosen)) return DataDirectory(chosen)

    // A stored choice can stop working (unplugged drive, removed permission). The default location
    // is a better landing spot than a fresh local copy, and the notice says what happened.
    if (isWritableDirectory(primary)) {
        return DataDirectory(
            primary,
            chosen?.let { "你选的书库 $it 现在不可写，本次先用默认位置 $primary。" },
        )
    }

    val fallback = sequenceOf(runtimeLocal, temp).firstOrNull { isWritableDirectory(it) }
        // Nothing writable anywhere: stay where the user expects the library and say so.
        ?: return DataDirectory(chosen ?: primary, readOnlyMessage(chosen ?: primary))
    val seeded = seedFrom(chosen ?: primary, fallback)
    val notice = buildString {
        if (chosen != null) {
            append("你选的书库 $chosen 现在不可写，本次先改用 $fallback。")
        } else {
            append("默认书库 $primary 不可写，本次改用 $fallback。")
        }
        when {
            seeded -> append("已复制一份书库过去，改动不会影响原书库。")
            fallback == temp -> append("这是系统临时目录，重启后可能被清理，重要内容记得导出。")
            else -> append("那里还没有书库，导入的书会存在这个目录。")
        }
    }
    return DataDirectory(fallback, notice)
}

/** Creates [dir] and really writes into it: mode bits alone lie on sandboxed macOS and read-only volumes. */
internal fun isWritableDirectory(dir: Path): Boolean = runCatching {
    java.nio.file.Files.createDirectories(dir)
    val probe = java.nio.file.Files.createTempFile(dir, ".write-probe", "")
    java.nio.file.Files.deleteIfExists(probe)
    true
}.getOrDefault(false)

/**
 * Copies `library/` (and the two settings files) from [from] to [to] once. Returns false when there
 * was nothing to copy or the target already has a library — never overwrites an existing shelf.
 */
internal fun seedFrom(from: Path, to: Path): Boolean {
    val source = from.resolve("library")
    val target = to.resolve("library")
    if (java.nio.file.Files.exists(target)) return false
    if (!java.nio.file.Files.isDirectory(source)) return false
    return runCatching {
        java.nio.file.Files.createDirectories(target)
        java.nio.file.Files.walk(source).use { paths ->
            paths.forEach { path ->
                val destination = target.resolve(source.relativize(path).toString())
                if (java.nio.file.Files.isDirectory(path)) {
                    java.nio.file.Files.createDirectories(destination)
                } else {
                    java.nio.file.Files.copy(
                        path,
                        destination,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            }
        }
        for (name in listOf("settings.json", "settings-stamps.json")) {
            val file = from.resolve(name)
            if (java.nio.file.Files.isRegularFile(file)) {
                java.nio.file.Files.copy(
                    file,
                    to.resolve(name),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }
        true
    }.getOrDefault(false)
}

private fun readOnlyMessage(dataDir: Path): String =
    "书库目录不可写：$dataDir\n" +
        "书能打开、能读，但进度、标注和设置都不会保存。\n" +
        "换一个可写目录：AGENTREADER_DATA_DIR=/path/to/data ./run.sh，或直接跑 ./run.sh。"

/**
 * `{userData}` — the same directory the Electron build uses, so the shelf is shared:
 * macOS `~/Library/Application Support/AgentReader`, Windows `%APPDATA%\AgentReader`,
 * Linux `~/.config/AgentReader`. `AGENTREADER_DATA_DIR` overrides it for tests.
 */
/**
 * The window icon, generated into `src/main/resources/icon.png` by `tools/make-icons.py`.
 *
 * Missing is survivable: an invisible icon is a cosmetic problem, a thrown one is a window that
 * never opens. `BrandingTest` is what actually guarantees the file ships.
 */
@Composable
private fun appWindowIcon(): Painter? {
    // A composable call cannot sit inside runCatching (the lambda is not @Composable), so the
    // lookup is checked first and the painter is only asked for when the file is actually there.
    val present = remember { object {}.javaClass.getResource("/icon.png") != null }
    return if (present) painterResource("icon.png") else null
}

/**
 * The dock/taskbar icon for an unpackaged run.
 *
 * `jpackage` bakes branding/icon.icns into the bundle, but `./run.sh` starts a bare JVM, and the Dock
 * then shows the Java launcher's coffee cup — which is what made the mobile-first rebuild look like a
 * different product in the Dock. AWT's Taskbar is the only cross-launcher hook; on systems without
 * one it throws, so the whole thing is best-effort.
 */
private fun installTaskbarIcon() {
    val failure = runCatching {
        val stream = object {}.javaClass.getResourceAsStream("/icon.png")
            ?: error("classpath 里没有 /icon.png")
        val image = stream.use { javax.imageio.ImageIO.read(it) } ?: error("icon.png 解不出来")
        java.awt.Taskbar.getTaskbar().setIconImage(image)
    }.exceptionOrNull()
    // Not fatal (the packaged bundle gets its icon from Info.plist), but a silent failure here is
    // exactly how "the Dock shows the Java coffee cup" would come back unnoticed.
    failure?.let { System.err.println("[AgentReader] Dock 图标没设上：${it.message}") }
}

fun dataDir(): Path =
    System.getenv("AGENTREADER_DATA_DIR")?.takeIf { it.isNotBlank() }?.let { Paths.get(it) }
        ?: platformDataDir()

/**
 * The platform's shared Electron location, ignoring `AGENTREADER_DATA_DIR`. Used by the host's own
 * preference file, which has to live somewhere stable even when that variable points elsewhere.
 */
fun platformDataDir(): Path {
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

/**
 * Directory picker for 设置 → 本机书库. `JFileChooser` in DIRECTORIES_ONLY mode is the one folder
 * dialog that behaves the same on macOS, Windows and Linux without shipping a native bridge.
 */
private fun chooseDirectory(parent: java.awt.Window?, start: Path): Path? {
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = "选择书库目录"
        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
        currentDirectory = start.toFile().takeIf { it.isDirectory } ?: Paths.get("").toFile()
    }
    return if (chooser.showDialog(parent, "使用这个目录") == javax.swing.JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.toPath()
    } else {
        null
    }
}

/** Opens the data directory in the platform file manager; a no-op if the system refuses. */
private fun revealDirectory(dir: Path) {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    val command = when {
        os.contains("mac") -> listOf("open", dir.toString())
        os.contains("win") -> listOf("explorer", dir.toString())
        else -> listOf("xdg-open", dir.toString())
    }
    runCatching { ProcessBuilder(command).start() }
}

/**
 * Restarts the app in place so a new library directory takes effect without the user hunting for the
 * window and the binary they launched. Falls back to a message when the process cannot be re-executed
 * (a launcher that does not expose its command line).
 */
private fun relaunchApp(): Boolean {
    val info = ProcessHandle.current().info()
    val command = info.command().orElse(null) ?: return false
    val arguments = info.arguments().orElse(emptyArray()).toList()
    val started = runCatching {
        ProcessBuilder(listOf(command) + arguments)
            .directory(Paths.get("").toAbsolutePath().toFile())
            .inheritIO()
            .start()
    }.isSuccess
    if (started) exitProcess(0)
    return started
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
