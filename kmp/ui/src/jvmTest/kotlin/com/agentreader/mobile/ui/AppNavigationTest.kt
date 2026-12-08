package com.agentreader.mobile.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * System back walks the shell one screen at a time. These tests pin the order — settings subpage,
 * then the shelf tab, then "nothing left, let the OS finish the activity" — because the regression
 * they guard against was a settings subpage that had nowhere to go and quit the app instead.
 */
class AppNavigationTest {

    @Test
    fun aSettingsSubpageClosesBackToTheListFirst() {
        val navigation = AppNavigation(initialTab = AppTab.Settings)
        navigation.openSettingsPage(SettingsPage.Sync)

        assertTrue(navigation.inSettingsSubpage)
        assertTrue(navigation.back())

        assertEquals(SettingsPage.Root, navigation.settingsPage)
        assertEquals(AppTab.Settings, navigation.tab, "closing the subpage must not leave 设置")
    }

    @Test
    fun theListClosesBackToTheShelfAndOnlyThenLetsTheSystemHaveIt() {
        val navigation = AppNavigation(initialTab = AppTab.Settings)
        navigation.openSettingsPage(SettingsPage.Appearance)

        assertTrue(navigation.back())
        assertEquals(SettingsPage.Root, navigation.settingsPage)

        assertTrue(navigation.canGoBack)
        assertTrue(navigation.back())
        assertEquals(AppTab.Shelf, navigation.tab)

        // Nothing of ours is left: a disabled BackHandler, so Android finishes the activity.
        assertFalse(navigation.canGoBack)
        assertFalse(navigation.back())
    }

    @Test
    fun theShelfTabHasNothingToClose() {
        val navigation = AppNavigation()

        assertEquals(AppTab.Shelf, navigation.tab)
        assertEquals(SettingsPage.Root, navigation.settingsPage)
        assertFalse(navigation.canGoBack)
        assertFalse(navigation.back())
    }

    @Test
    fun everyOtherTabClosesBackToTheShelf() {
        for (tab in listOf(AppTab.Notes, AppTab.Chats, AppTab.Settings)) {
            val navigation = AppNavigation(initialTab = tab)
            assertTrue(navigation.canGoBack, "from $tab")
            assertTrue(navigation.back(), "from $tab")
            assertEquals(AppTab.Shelf, navigation.tab, "from $tab")
        }
    }

    @Test
    fun reenteringATabStartsAtItsRoot() {
        val navigation = AppNavigation(initialTab = AppTab.Settings)
        navigation.openSettingsPage(SettingsPage.ReadAloud)

        navigation.selectTab(AppTab.Notes)
        assertEquals(SettingsPage.Root, navigation.settingsPage, "the subpage must not linger off screen")

        navigation.selectTab(AppTab.Settings)
        assertEquals(AppTab.Settings, navigation.tab)
        assertEquals(SettingsPage.Root, navigation.settingsPage)
    }

    @Test
    fun reselectingTheSameTabKeepsTheSubpageOpen() {
        val navigation = AppNavigation(initialTab = AppTab.Settings)
        navigation.openSettingsPage(SettingsPage.Library)

        navigation.selectTab(AppTab.Settings)

        assertEquals(SettingsPage.Library, navigation.settingsPage)
    }

    @Test
    fun deepLinkNamesAreCaseInsensitiveAndFallBackToTheRoots() {
        assertEquals(AppTab.Shelf, appTabByName(null))
        assertEquals(AppTab.Shelf, appTabByName("nope"))
        assertEquals(AppTab.Notes, appTabByName("notes"))
        assertEquals(AppTab.Settings, appTabByName("SETTINGS"))

        assertEquals(SettingsPage.Root, SettingsPage.byName(null))
        assertEquals(SettingsPage.Root, SettingsPage.byName("tsr"))
        assertEquals(SettingsPage.ReadAloud, SettingsPage.byName("readaloud"))
        assertEquals(SettingsPage.Ai, SettingsPage.byName("AI"))
    }
}
