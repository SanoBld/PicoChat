package com.picochat.app

import com.picochat.app.core.LocaleManager
import com.picochat.app.data.store.ChatStore
import com.picochat.app.data.store.Prefs
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The list of chats and the menu of a wide window, reduced and brought back. PICO_PANEL_SHOTS=<folder> keeps pictures. */
class PanelsTest {
    @Test
    fun theListAndTheMenuAreReducedAndBroughtBack() {
        AppBootstrap.start()
        val saved = listOf(Prefs.introDone, Prefs.chatListCollapsed, Prefs.railCollapsed)
        val before = saved.map { it.value }
        Prefs.introDone.set(true)
        Prefs.chatListCollapsed.set(false)
        Prefs.chatListReduced.set("strip")
        Prefs.railCollapsed.set(true)
        Prefs.railReduced.set("icons")
        LocaleManager.apply("fr")
        val chats = listOf("Recette de crêpes", "Voyage à Lyon", "Idées de cadeaux").map { title ->
            ChatStore.create().id.also { ChatStore.rename(it, title) }
        }
        val shots = System.getenv("PICO_PANEL_SHOTS")?.let { File(it).apply { mkdirs() } }
        try {
            Stage(1200, 752, 1f).use { s ->
                fun shot(name: String) = shots?.let { s.photo(File(it, "$name.png")) }
                s.live(2.0)
                assertNotNull(s.find("Rechercher", exact = false))
                shot("1-ouvert")

                s.tap("Réduire la liste")
                assertTrue(Prefs.chatListCollapsed.value)
                assertNull(s.find("Voyage à Lyon de long", exact = true))
                assertNotNull(s.find("Agrandir la liste", exact = true))
                shot("2-fine-colonne")
                s.tap("Agrandir la liste")
                assertEquals(false, Prefs.chatListCollapsed.value)

                Prefs.chatListReduced.set("hidden")
                Prefs.railReduced.set("hidden")
                s.tap("Réduire la liste")
                assertNull(s.find("Agrandir la liste", exact = true))
                assertNotNull(s.find("Agrandir la barre latérale", exact = true))
                shot("3-tout-masque")
                s.tap("Ouvrir le menu")
                assertEquals(false, Prefs.chatListCollapsed.value)
                s.tap("Agrandir la barre latérale")
                assertEquals(false, Prefs.railCollapsed.value)

                // Dragging the edge changes the width, far to the left reduces the list
                val width = Prefs.chatListWidth.value
                fun handle() = checkNotNull(s.find("Glisser pour changer la largeur")).boundsInWindow.center
                s.swipe(0f, 90f, from = handle())
                assertTrue(Prefs.chatListWidth.value > width, "${Prefs.chatListWidth.value}")
                shot("4-elargi")
                s.swipe(0f, -400f, from = handle())
                assertTrue(Prefs.chatListCollapsed.value)

                Prefs.chatListReduced.set("strip")
                s.tab("Paramètres", 2.0)
                var down = 0
                while (s.find("Apparence") == null && down++ < 6) s.swipe(-300f)
                s.tap("Apparence", 2.0)
                s.tap("Barre de navigation, disposition", 2.0)
                var tries = 0
                while (s.find("Largeur de la liste") == null && tries++ < 6) s.swipe(-300f)
                s.swipe(-250f)
                assertNotNull(s.find("Largeur de la liste"))
                shot("5-reglages")
            }
        } finally {
            chats.forEach(ChatStore::delete)
            listOf(Prefs.chatListReduced, Prefs.railReduced, Prefs.chatListWidth).forEach { it.resetToDefault() }
            Prefs.introDone.set(before[0])
            Prefs.chatListCollapsed.set(before[1])
            Prefs.railCollapsed.set(before[2])
        }
    }
}
