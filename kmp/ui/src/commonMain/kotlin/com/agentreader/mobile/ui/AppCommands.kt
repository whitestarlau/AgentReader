package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The little bit of app-wide state a host needs to poke at from outside the composition.
 *
 * Today that is only the command palette: ⌘K lives in the desktop key handler, while the palette
 * itself is drawn by [AgentReaderApp], so the flag has to be shared rather than owned by either.
 */
class AppCommands {

    /** True while the ⌘K palette is on screen. */
    var paletteOpen by mutableStateOf(false)
        private set

    fun openPalette() {
        paletteOpen = true
    }

    fun closePalette() {
        paletteOpen = false
    }

    fun togglePalette() {
        paletteOpen = !paletteOpen
    }
}
