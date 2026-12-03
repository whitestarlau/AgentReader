package com.agentreader.mobile.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yuroyami.kitepdf.compose.KiteDocLayout

/** Reader panels a host can open from a menu or a shortcut. */
enum class ReaderPanelKind { Toc, Search, Annotations, Rect }

/** The three reading layouts the reader offers. */
enum class ReaderLayoutMode { Paged, Spread, Continuous }

fun ReaderLayoutMode.toKiteLayout(): KiteDocLayout = when (this) {
    ReaderLayoutMode.Paged -> KiteDocLayout.Paged(Orientation.Horizontal)
    ReaderLayoutMode.Spread -> KiteDocLayout.Spread(Orientation.Horizontal)
    ReaderLayoutMode.Continuous -> KiteDocLayout.Continuous(Orientation.Vertical)
}

fun KiteDocLayout.toMode(): ReaderLayoutMode = when (this) {
    is KiteDocLayout.Spread -> ReaderLayoutMode.Spread
    is KiteDocLayout.Continuous -> ReaderLayoutMode.Continuous
    else -> ReaderLayoutMode.Paged
}

/**
 * A tiny command bus between a host and the reader composable: the desktop menu bar and the
 * keyboard need to reach state that lives inside [AgentReaderApp]. The reader registers its
 * handlers while it is on screen and clears them on the way out, so a host keeps one instance
 * for the whole app and the calls are no-ops on the shelf.
 */
class ReaderCommands {

    /** True while a document is open; menus can disable themselves otherwise. */
    var hasDocument by mutableStateOf(false)
        private set

    /** The layout in use right now, so a menu can show a check mark. */
    var layout by mutableStateOf(ReaderLayoutMode.Paged)
        private set

    /** True while a sheet, the chat screen or rect mode is on top of the page. */
    var hasOverlay by mutableStateOf(false)
        private set

    private var panelHandler: ((ReaderPanelKind) -> Unit)? = null
    private var layoutHandler: ((ReaderLayoutMode) -> Unit)? = null
    private var pageHandler: ((Int) -> Unit)? = null
    private var chatHandler: (() -> Unit)? = null
    private var escapeHandler: (() -> Unit)? = null

    fun openPanel(kind: ReaderPanelKind) = panelHandler?.invoke(kind).let { }

    fun chooseLayout(mode: ReaderLayoutMode) = layoutHandler?.invoke(mode).let { }

    /** Positive [delta] goes forward by that many pages. */
    fun turnPage(delta: Int) = pageHandler?.invoke(delta).let { }

    fun toggleChat() = chatHandler?.invoke().let { }

    /** Escape: close the top-most overlay, if any. */
    fun escape() = escapeHandler?.invoke().let { }

    internal fun attach(
        layout: ReaderLayoutMode,
        onPanel: (ReaderPanelKind) -> Unit,
        onLayout: (ReaderLayoutMode) -> Unit,
        onPage: (Int) -> Unit,
        onChat: () -> Unit,
        onEscape: () -> Unit,
    ) {
        hasDocument = true
        this.layout = layout
        panelHandler = onPanel
        layoutHandler = onLayout
        pageHandler = onPage
        chatHandler = onChat
        escapeHandler = onEscape
    }

    internal fun detach() {
        hasDocument = false
        hasOverlay = false
        panelHandler = null
        layoutHandler = null
        pageHandler = null
        chatHandler = null
        escapeHandler = null
    }

    internal fun reportLayout(mode: ReaderLayoutMode) {
        layout = mode
    }

    internal fun reportOverlay(open: Boolean) {
        hasOverlay = open
    }
}
