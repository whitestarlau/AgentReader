package com.agentreader.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.agentreader.mobile.ai.AiConfig
import com.agentreader.mobile.ai.WebSearchConfig
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.sync.SettingsFile
import io.github.yuroyami.kitepdf.compose.KiteDocLayout
import kotlinx.coroutines.launch

internal enum class AppTab(val label: String, val icon: ArIcon) {
    Shelf("书架", ArIcon.Book),
    Notes("标注", ArIcon.Notes),
    Chats("对话", ArIcon.Chat),
    Settings("设置", ArIcon.Settings),
}

private data class PendingReader(
    val annotationId: String? = null,
    val conversationId: String? = null,
    val openChat: Boolean = false,
)

/**
 * The whole app: a shelf, the two library-wide destinations, settings, and a reader that shows one
 * document. The host only provides the file picker, so the same composable runs on every platform.
 *
 * The shell's colours now follow the reading theme (see [AgentReaderTheme]); the prototype's three
 * themes are therefore visible on the shelf, in panels and in the reader alike.
 */
@Composable
fun AgentReaderApp(
    state: ReaderAppState,
    onPickFile: () -> Unit,
    syncController: SyncController? = null,
    aiSettings: AiSettingsController? = null,
    aiConfig: () -> AiConfig? = { null },
    webSearchConfig: () -> WebSearchConfig? = { null },
    saveFile: ((String, String, ByteArray) -> Unit)? = null,
    /** Phones page one page at a time; a desktop window is better off scrolling. */
    initialLayout: KiteDocLayout = KiteDocLayout.Paged(androidx.compose.foundation.gestures.Orientation.Horizontal),
    /** Menu bar / keyboard bridge; hosts that have neither can leave it null. */
    commands: ReaderCommands? = null,
    /** Called when the user picks a different reading layout, so the host can remember it. */
    onLayoutChanged: ((ReaderLayoutMode) -> Unit)? = null,
    ttsEngineFactory: (() -> com.agentreader.mobile.tts.TtsEngine?)? = null,
    ttsExtraEngines: (() -> List<com.agentreader.mobile.tts.TtsEngine>)? = null,
    /** Where read-aloud preferences live; null hides the 朗读 settings tab. */
    ttsSettings: SettingsFile? = null,
    /** Where the theme and font size live; null keeps the in-memory defaults. */
    appearanceSettings: SettingsFile? = null,
    onlineTtsKeyProvider: (() -> String)? = null,
    onOnlineTtsKeyChange: ((String) -> Unit)? = null,
    readAloudController: com.agentreader.mobile.tts.ReadAloudController? = null,
    /** The platform voice, for 设置 → 朗读 (status, voice picker, 试听). */
    readAloudSystemVoice: com.agentreader.mobile.tts.SystemVoiceEngine? = null,
    onReadAloudActiveChanged: ((Boolean) -> Unit)? = null,
    /** Screenshot / deep-link entry ("shelf", "notes", "chats", "settings"); null starts on the shelf. */
    initialTab: String? = null,
    /** Which settings sub-page to open first ("library", "appearance", …); null opens the list. */
    initialSettingsPage: String? = null,
    /** A book id to select on the shelf, so the desktop inspector is not empty in screenshots. */
    initialShelfSelection: String? = null,
    /** Shared with the host so ⌘K can open the palette that this composable draws. */
    appCommands: AppCommands? = null,
    /** Where this run keeps its library; null hides the storage section in 设置 → 本机书库. */
    dataDirectory: DataDirectoryInfo? = null,
    /** Opens a folder picker; the host stores the choice and asks for a restart. */
    onChangeDataDirectory: (() -> Unit)? = null,
    /** Forgets a stored choice and goes back to the platform default. */
    onResetDataDirectory: (() -> Unit)? = null,
    /** Reveals the current directory in Finder / Explorer / the file manager. */
    onRevealDataDirectory: (() -> Unit)? = null,
    /**
     * Which of the three layouts this host draws. Phones and tablets pick by window width and never
     * see the desktop shell; the desktop host always draws the desktop shell; see [ArDevicePolicy].
     */
    devicePolicy: ArDevicePolicy = ArDevicePolicy.Mobile,
) {
    val scope = rememberCoroutineScope()
    val covers = remember(state.engine) { CoverCache(state.engine, scope) }
    var appearance by remember {
        mutableStateOf(appearanceSettings?.let { ReaderAppearancePreference.read(it) } ?: ReaderAppearance())
    }
    // The shell's back stack lives here rather than inside SettingsScreen: the system back gesture
    // has to be able to walk out of a settings subpage (see [AppNavigation]).
    val navigation = remember(initialTab, initialSettingsPage) {
        AppNavigation(
            initialTab = appTabByName(initialTab),
            initialSettingsPage = SettingsPage.byName(initialSettingsPage),
        )
    }
    val tab = navigation.tab
    // The chat panel's "去设置" shortcut: close the document and land on the AI page.
    val openAiSettings: () -> Unit = {
        state.backToShelf()
        navigation.selectTab(AppTab.Settings)
        navigation.openSettingsPage(SettingsPage.Ai)
    }
    var pending by remember { mutableStateOf<PendingReader?>(null) }

    SystemBackHandler(
        paletteOpen = appCommands?.paletteOpen == true,
        docOpen = state.opened != null,
        commands = commands,
        state = state,
        navigation = navigation,
        onClosePalette = { appCommands?.closePalette() },
    )

    LaunchedEffect(appearanceSettings) {
        if (appearanceSettings != null) {
            val look = ReaderAppearancePreference.read(appearanceSettings)
            appearance = look
            state.typography = look.toTypography()
        }
    }

    val changeAppearance: (ReaderAppearance) -> Unit = { next ->
        val reflowChanged = next.fontScale != appearance.fontScale ||
            next.lineHeight != appearance.lineHeight ||
            next.font != appearance.font ||
            next.theme != appearance.theme
        appearance = next
        appearanceSettings?.let { settings ->
            ReaderAppearancePreference.write(settings, next)
            settings.lastWriteError?.let { state.reportError("外观设置没能保存：$it") }
        }
        state.typography = next.toTypography()
        if (reflowChanged && state.opened?.isEpub == true) state.reopen()
    }

    AgentReaderTheme(appearance.theme) {
        ArWindowSize(devicePolicy) {
            Surface(
                // The background is painted before the insets are taken out, so it reaches behind
                // the status and navigation bars: that is what "edge to edge" looks like here. It
                // used to be the other way round, which left the window's own #1E1E1E showing as a
                // black strip above a light shelf.
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                LaunchedEffect(state, syncController) {
                    state.downloader = syncController?.let { controller -> { id -> controller.downloadOriginal(id) } }
                }

                Box(
                    // Content keeps clear of the bars — and of the keyboard. The union matters on
                    // Android 11+: with the window drawing behind the IME, `adjustResize` no longer
                    // shrinks the window, so the app has to inset itself or a focused field ends up
                    // under the keyboard.
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.ime)),
                ) {
                    val doc = state.opened
                    if (doc != null) {
                        ReaderScreen(
                            state = state,
                            doc = doc,
                            onOpenAiSettings = openAiSettings,
                            appearance = appearance,
                            onAppearanceChange = changeAppearance,
                            aiConfig = aiConfig,
                            webSearchConfig = webSearchConfig,
                            saveFile = saveFile,
                            initialLayout = initialLayout,
                            commands = commands,
                            onLayoutChanged = onLayoutChanged,
                            ttsEngineFactory = ttsEngineFactory,
                            ttsExtraEngines = ttsExtraEngines,
                            ttsSettings = ttsSettings,
                            externalController = readAloudController,
                            onReadAloudActiveChanged = onReadAloudActiveChanged,
                            pendingAnnotationId = pending?.annotationId,
                            onPendingAnnotationConsumed = {
                                pending = pending?.copy(annotationId = null)
                            },
                            startWithChat = pending?.openChat == true,
                            chatConversationId = pending?.conversationId,
                            onChatRequestConsumed = {
                                pending = pending?.copy(openChat = false)
                            },
                            onChatConversationConsumed = {
                                pending = pending?.copy(conversationId = null)
                            },
                        )
                    } else {
                        AppShell(
                            tab = tab,
                            onTab = { next ->
                                navigation.selectTab(next)
                                pending = null
                            },
                            onPickFile = onPickFile,
                            docCount = state.docs.size,
                            onPalette = appCommands?.let { commands -> { commands.openPalette() } },
                        ) {
                            when (tab) {
                                AppTab.Shelf -> ShelfScreen(
                                    state = state,
                                    covers = covers,
                                    onPickFile = onPickFile,
                                    shelfSettings = appearanceSettings,
                                    initialSelection = initialShelfSelection,
                                )

                                AppTab.Notes -> NotesScreen(
                                    state = state,
                                    onOpenBook = { docId, annotationId ->
                                        pending = PendingReader(annotationId = annotationId)
                                        state.open(docId)
                                    },
                                )

                                AppTab.Chats -> ChatsScreen(
                                    state = state,
                                    onOpenBook = { docId, conversationId ->
                                        pending = PendingReader(conversationId = conversationId, openChat = true)
                                        state.open(docId)
                                    },
                                )

                                AppTab.Settings -> SettingsScreen(
                                    controller = syncController,
                                    ai = aiSettings,
                                    readAloudSettings = ttsSettings,
                                    appearance = appearance,
                                    onAppearanceChange = changeAppearance,
                                    onlineTtsKeyProvider = onlineTtsKeyProvider,
                                    onOnlineTtsKeyChange = onOnlineTtsKeyChange,
                                    systemVoice = readAloudSystemVoice,
                                    onLibraryChanged = {
                                        state.refresh()
                                        navigation.selectTab(AppTab.Shelf)
                                    },
                                    dataDirectory = dataDirectory,
                                    onChangeDataDirectory = onChangeDataDirectory,
                                    onResetDataDirectory = onResetDataDirectory,
                                    onRevealDataDirectory = onRevealDataDirectory,
                                    page = navigation.settingsPage,
                                    onPageChange = navigation::openSettingsPage,
                                )
                            }
                        }
                    }

                    if (state.busy) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    if (appCommands?.paletteOpen == true) {
                        CommandPalette(
                            entries = paletteEntries(
                                state = state,
                                tab = tab,
                                onTab = navigation::selectTab,
                                onPickFile = onPickFile,
                                onTheme = {
                                    val themes = ReaderAppearanceTheme.entries
                                    val next = themes[(themes.indexOf(appearance.theme) + 1) % themes.size]
                                    changeAppearance(appearance.copy(theme = next))
                                },
                                themeLabel = appearance.theme.label,
                            ),
                            onDismiss = { appCommands.closePalette() },
                        )
                    }

                    state.error?.let { message ->
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Text(message, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            }
        }
    }
}

/**
 * System back, innermost screen first: the ⌘K palette, then the reader (open sheet or chat, then
 * the document itself), then the shell (settings subpage, then the shelf tab). When none of those
 * is on screen the handler is disabled, so the OS finishes the activity — which is what a phone
 * expects when the shelf is the top screen.
 *
 * The Android host used to do this alone with a single "is a document open?" test. A settings
 * subpage therefore had nothing to close, back finished the activity, and 设置 → 云同步 looked like
 * it quit the app. Keeping the chain next to the state it walks through fixes that on every host.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SystemBackHandler(
    paletteOpen: Boolean,
    docOpen: Boolean,
    commands: ReaderCommands?,
    state: ReaderAppState,
    navigation: AppNavigation,
    onClosePalette: () -> Unit,
) {
    BackHandler(enabled = paletteOpen || docOpen || navigation.canGoBack) {
        when {
            paletteOpen -> onClosePalette()
            docOpen -> if (commands?.hasOverlay == true) commands.escape() else state.backToShelf()
            else -> navigation.back()
        }
    }
}

private fun ReaderAppearance.toTypography(): DocumentEngine.EpubTypography =
    DocumentEngine.EpubTypography(
        fontSize = epubFontSize,
        lineHeightScale = lineHeight.toDouble(),
        fontFamily = font.family,
        textColor = ReaderAppearanceColors.textColor(theme),
    )

@Composable
private fun AppShell(
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    onPickFile: () -> Unit,
    docCount: Int,
    /** Desktop-only: the ⌘K hint row in the sidebar. */
    onPalette: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val width = LocalArWidth.current
    when (width) {
        ArWidth.Phone -> {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                    PhoneNavigation(tab, onTab)
                }
                if (tab == AppTab.Shelf) {
                    ImportFab(
                        onClick = onPickFile,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 82.dp),
                    )
                }
            }
        }

        ArWidth.Tablet -> {
            Row(Modifier.fillMaxSize()) {
                TabletRail(tab, onTab, onPickFile)
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        }

        ArWidth.Desktop -> {
            DesktopAppShell(
                tab = tab,
                onTab = onTab,
                onPickFile = onPickFile,
                docCount = docCount,
                onPalette = onPalette,
                content = content,
            )
        }
    }
}

@Composable
private fun PhoneNavigation(tab: AppTab, onTab: (AppTab) -> Unit) {
    Column {
        ArDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(MaterialTheme.colorScheme.background),
        ) {
            for (item in AppTab.entries) {
                NavItem(item, tab == item, onTab, Modifier.weight(1f), compact = false)
            }
        }
    }
}

@Composable
private fun TabletRail(
    tab: AppTab,
    onTab: (AppTab) -> Unit,
    onPickFile: () -> Unit,
) {
    Row(
        Modifier.fillMaxHeight().width(88.dp).background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            Modifier.fillMaxHeight().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.Book, Modifier.size(22.dp), MaterialTheme.colorScheme.onPrimary)
            }
            Column(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (item in AppTab.entries) {
                    NavItem(item, tab == item, onTab, Modifier.fillMaxWidth(), compact = true)
                }
            }
            Box(Modifier.weight(1f))
            Box(
                Modifier
                    .size(56.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onPickFile),
                contentAlignment = Alignment.Center,
            ) {
                ArIconGlyph(ArIcon.Plus, Modifier.size(24.dp), MaterialTheme.colorScheme.onPrimary)
            }
        }
        Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outline))
    }
}

@Composable
private fun NavItem(
    item: AppTab,
    selected: Boolean,
    onTab: (AppTab) -> Unit,
    modifier: Modifier,
    compact: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (selected) colors.primary else LocalArColors.current.textMuted
    Column(
        modifier
            .height(if (compact) 58.dp else 64.dp)
            .clickable { onTab(item) }
            .padding(vertical = if (compact) 4.dp else 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(width = 54.dp, height = 30.dp)
                .clip(CircleShape)
                .background(if (selected) colors.primaryContainer else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            ArIconGlyph(item.icon, Modifier.size(22.dp), tint)
        }
        Text(
            item.label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun ImportFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(48.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ArIconGlyph(ArIcon.Plus, Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimary)
        Text(
            "导入",
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
