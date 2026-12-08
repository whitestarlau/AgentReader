package com.agentreader.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The shell's whole navigation state: one bottom-bar tab, and at most one settings subpage.
 *
 * It is hoisted out of [SettingsScreen] because the system back gesture has to see it. Back used to
 * be decided by the Android host alone, with a single "is a document open?" test, so 设置 → 显示 /
 * 云同步 / 朗读 … had nothing to close and the activity finished instead: from a second-level
 * settings page the app looked like it quit.
 *
 * This is not a router. The reader owns the open document, and [back] only describes the stack the
 * shell itself draws.
 */
internal class AppNavigation(
    initialTab: AppTab = AppTab.Shelf,
    initialSettingsPage: SettingsPage = SettingsPage.Root,
) {
    var tab by mutableStateOf(initialTab)
        private set

    /** [SettingsPage.Root] while the settings list is on screen, the subpage otherwise. */
    var settingsPage by mutableStateOf(initialSettingsPage)
        private set

    /** True while a subpage covers the settings list, i.e. one back press has somewhere to go. */
    val inSettingsSubpage: Boolean get() = settingsPage != SettingsPage.Root

    /** True when the shell itself can consume a back press; open documents are the reader's job. */
    val canGoBack: Boolean get() = inSettingsSubpage || tab != AppTab.Shelf

    /** A bottom-bar or palette jump: entering another tab always starts at that tab's root. */
    fun selectTab(next: AppTab) {
        if (next != tab) settingsPage = SettingsPage.Root
        tab = next
    }

    /** The only forward step in the shell: opening one of the settings subpages. */
    fun openSettingsPage(next: SettingsPage) {
        settingsPage = next
    }

    /**
     * One system-back press inside the shell: close the settings subpage first, then fall back to
     * the shelf tab. False means the shell has nothing left, so the host lets the OS finish the
     * activity.
     */
    fun back(): Boolean {
        if (inSettingsSubpage) {
            settingsPage = SettingsPage.Root
            return true
        }
        if (tab != AppTab.Shelf) {
            tab = AppTab.Shelf
            return true
        }
        return false
    }
}

/** The shell starts on the shelf; the tab name comes from a host's deep link ("notes", "settings"…). */
internal fun appTabByName(name: String?): AppTab =
    name?.let { wanted -> AppTab.entries.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
        ?: AppTab.Shelf
