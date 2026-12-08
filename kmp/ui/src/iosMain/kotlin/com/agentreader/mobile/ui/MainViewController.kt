package com.agentreader.mobile.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.window.ComposeUIViewController
import com.agentreader.mobile.engine.DocumentEngine
import com.agentreader.mobile.engine.Library
import com.agentreader.mobile.sync.SettingsFile
import com.agentreader.mobile.sync.SyncStore
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UniformTypeIdentifiers.UTTypeEPUB
import platform.UniformTypeIdentifiers.UTTypePDF
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume

/**
 * The iOS entry point the SwiftUI host calls:
 *
 * ```swift
 * struct ComposeView: UIViewControllerRepresentable {
 *     func makeUIViewController(context: Context) -> UIViewController {
 *         MainViewControllerKt.MainViewController()
 *     }
 * }
 * ```
 */
fun MainViewController(): UIViewController = ComposeUIViewController {
    val engine = remember { DocumentEngine(Library(documentsLibraryPath())) }
    val secrets = remember {
        com.agentreader.mobile.secrets.createSecretStore(
            "agentreader",
            documentsLibraryPath().removeSuffix("/library"),
        )
    }
    val syncController = remember {
        val base = documentsLibraryPath().removeSuffix("/library")
        val settings = SettingsFile("$base/settings.json", "$base/settings-stamps.json")
        com.agentreader.mobile.sync.SecretMigration.migrate(settings, secrets)
        SyncController(
            library = engine.library,
            settings = settings,
            store = SyncStore("$base/sync"),
            secrets = secrets,
        )
    }
    val settingsFile = remember { SettingsFile("${documentsLibraryPath().removeSuffix("/library")}/settings.json", "${documentsLibraryPath().removeSuffix("/library")}/settings-stamps.json") }
    val aiConfig: () -> com.agentreader.mobile.ai.AiConfig? = {
        val values = settingsFile.readValues()
        val url = values["aiBaseUrl"].orEmpty()
        if (url.isBlank()) null else com.agentreader.mobile.ai.AiConfig(
            baseUrl = url,
            apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.AI_API_KEY).orEmpty(),
            model = values["aiModel"].orEmpty().ifEmpty { "gpt-4o-mini" },
            api = values["aiApi"].orEmpty().ifEmpty { "openai" },
        )
    }
    val webSearchConfig: () -> com.agentreader.mobile.ai.WebSearchConfig? = {
        val values = settingsFile.readValues()
        if (values["webSearchEnabled"] != "1") null else com.agentreader.mobile.ai.WebSearchConfig(
            backend = values["webSearchBackend"].orEmpty().ifEmpty { "duckduckgo" },
            apiKey = secrets.get(com.agentreader.mobile.secrets.SecretKeys.WEB_SEARCH_API_KEY).orEmpty(),
            maxResults = values["webSearchMaxResults"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5,
        )
    }
    val state = rememberReaderAppState(engine)
    val scope = rememberCoroutineScope()
    val picker = remember { IosDocumentPicker() }
    val exporter = remember { IosFileExporter() }

    // Read-aloud for iOS: one controller for the whole screen, with the audio session and
    // lock-screen controls installed as soon as it exists.
    val readAloud = remember { IosReadAloudController(settingsFile) }
    DisposableEffect(readAloud) {
        onDispose { readAloud.close() }
    }

    // Files delivered by other apps land here; on a cold start they wait in IosIncoming.
    DisposableEffect(state) {
        IosIncoming.listen { name, bytes -> state.import(name, bytes) }
        onDispose { IosIncoming.clear() }
    }
    AgentReaderApp(
        state = state,
        syncController = syncController,
        aiSettings = AiSettingsController(settingsFile, secrets),
        aiConfig = aiConfig,
        webSearchConfig = webSearchConfig,
        onPickFile = {
            scope.launch {
                picker.pick()?.let { (name, path) -> state.importPath(name, path) }
            }
        },
        initialLayout = ReaderLayoutPreference.read(settingsFile).toKiteLayout(),
        onLayoutChanged = { mode -> ReaderLayoutPreference.write(settingsFile, mode) },
        ttsSettings = settingsFile,
        appearanceSettings = settingsFile,
        readAloudController = readAloud.controller,
        readAloudSystemVoice = readAloud.systemVoice,
        onReadAloudActiveChanged = { active -> readAloud.setActive(active) },
        saveFile = { name, _, bytes -> exporter.export(name, bytes) },
    )
}

/** `Documents/library`, the iOS counterpart of the desktop's `{userData}/library`. */
fun documentsLibraryPath(): String {
    val urls = NSFileManager.defaultManager.URLsForDirectory(NSDocumentDirectory, NSUserDomainMask)
    val base = (urls.firstOrNull() as? NSURL)?.path ?: "/tmp"
    return "$base/library"
}

/**
 * Presents `UIDocumentPickerViewController` and returns the picked file as bytes.
 * The picker is asked for a copy (`asCopy = true`), so the file needs no security-scoped
 * bookmarks and can be read straight away.
 */
class IosDocumentPicker {

    private var delegate: PickerDelegate? = null

    @OptIn(ExperimentalForeignApi::class)
    suspend fun pick(): Pair<String, String>? = suspendCancellableCoroutine { continuation ->
        val presenter = topViewController() ?: run {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }

        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypePDF, UTTypeEPUB),
            asCopy = true,
        )
        val pickerDelegate = PickerDelegate { url ->
            picker.dismissViewControllerAnimated(true, null)
            delegate = null
            if (continuation.isActive) {
                // `asCopy = true` already put the file inside our sandbox, so hand the path on and
                // let the engine stream it in instead of materialising a whole book in memory.
                continuation.resume(
                    url?.path?.let { path -> (url.lastPathComponent ?: "document") to path },
                )
            }
        }
        delegate = pickerDelegate
        picker.delegate = pickerDelegate
        presenter.presentViewController(picker, animated = true, completion = null)

        continuation.invokeOnCancellation {
            runCatching { picker.dismissViewControllerAnimated(false, null) }
            delegate = null
        }
    }
}

private class PickerDelegate(
    private val onResult: (NSURL?) -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>,
    ) {
        onResult(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onResult(null)
    }
}

internal fun topViewController(): UIViewController? {
    val window = UIApplication.sharedApplication.keyWindow
        ?: UIApplication.sharedApplication.windows.firstOrNull() as? UIWindow
        ?: return null
    var controller = window.rootViewController
    while (controller?.presentedViewController != null) {
        controller = controller.presentedViewController
    }
    return controller
}

@OptIn(ExperimentalForeignApi::class)
internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    val bytesCopy = ByteArray(size)
    bytesCopy.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return bytesCopy
}
