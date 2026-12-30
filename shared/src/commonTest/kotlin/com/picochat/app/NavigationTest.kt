package com.picochat.app

import com.picochat.app.ui.navigation.AppTab
import com.picochat.app.ui.navigation.NavController
import com.picochat.app.ui.screens.chat.ChatDrafts
import com.picochat.app.ui.screens.chat.ChatStart
import com.picochat.app.ui.screens.home.newChat
import com.picochat.app.ui.screens.home.showChat
import com.picochat.app.ui.screens.settings.SettingsTabs
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigationTest {
    @Test
    fun startsOnANewChat() {
        val nav = NavController()
        assertEquals(AppTab.Home, nav.selectedTab)
        assertNull(nav.home.chatId)
        assertFalse(nav.canGoBack, "nothing to leave: the system closes the app")
        assertFalse(nav.back())
    }

    @Test
    fun savedStartupTabsKeepTheirMeaning() {
        // 0, 1 and 2 were saved by versions that had three tabs
        assertEquals(listOf(AppTab.Home, AppTab.Models, AppTab.Settings), (0..2).map(AppTab::byId))
        assertEquals(AppTab.Home, AppTab.byId(99))
        assertEquals(AppTab.entries.size, AppTab.entries.distinctBy { it.id }.size)
    }

    @Test
    fun backGoesFromThePageToTheTabToTheMainPage() {
        val nav = NavController()
        nav.home.created("a")
        nav.selectTab(AppTab.Settings)
        nav.push("settings_chat") { }

        assertTrue(nav.back())
        assertFalse(nav.canPop)
        assertEquals(AppTab.Settings, nav.selectedTab)
        assertTrue(nav.back())
        assertEquals(AppTab.Home, nav.selectedTab)
        assertEquals("a", nav.home.chatId, "the chat is still open")
        assertTrue(nav.back())
        assertNull(nav.home.chatId)
        assertFalse(nav.back())
    }

    @Test
    fun backClosesTheSideMenuFirst() {
        val nav = NavController()
        nav.home.created("a")
        nav.menuOpen = true
        assertTrue(nav.back())
        assertFalse(nav.menuOpen)
        assertEquals("a", nav.home.chatId)
        nav.menuOpen = true
        nav.selectTab(AppTab.Settings)
        assertFalse(nav.menuOpen)
    }

    @Test
    fun onTheMainPageAChatOpensInPlace() {
        val nav = NavController()
        nav.showChat("a")
        assertFalse(nav.canPop)
        assertEquals("a", nav.home.chatId)
    }

    @Test
    fun aChatOpensAsAPageOnPhonesAndNextToTheListOnWideWindows() {
        val nav = NavController()
        nav.selectTab(AppTab.Chats)
        nav.showChat("a")
        assertTrue(nav.canPop)
        assertNull(nav.home.chatId)
        nav.back()
        assertEquals(AppTab.Chats, nav.selectedTab)

        nav.paneState = true
        assertFalse(AppTab.Chats in AppTab.shown(nav.twoPane))
        assertEquals(AppTab.Home, nav.selectedTab, "the list is part of the main page")
        nav.showChat("b")
        assertFalse(nav.canPop)
        assertEquals("b", nav.home.chatId)
    }

    @Test
    fun newChatComesToTheFrontWithTheSharedText() {
        val nav = NavController()
        nav.home.open("a")
        nav.selectTab(AppTab.Models)
        nav.newChat(ChatStart(draft = "shared"))
        assertEquals(AppTab.Home, nav.selectedTab)
        assertNull(nav.home.chatId)
        assertEquals("shared", ChatDrafts[null])
        ChatDrafts[null] = ""
    }

    @Test
    fun aPageOpensBesideTheRailWhereThereIsOne() {
        val nav = NavController()
        nav.push("settings_chat") { }
        assertFalse(nav.besideRail(nav.stack.last()), "a phone: the page takes the whole screen")
        nav.railWidth = 240.dp
        assertTrue(nav.besideRail(nav.stack.last()))
    }

    @Test
    fun aSettingsPageOpensOnTheAskedTabOrItsFirstOne() {
        assertEquals("talk", SettingsTabs.start("chat", "talk").value)
        assertEquals("answers", SettingsTabs.start("chat").value)
        assertEquals("answers", SettingsTabs.start("chat", "gone").value)
    }
}
