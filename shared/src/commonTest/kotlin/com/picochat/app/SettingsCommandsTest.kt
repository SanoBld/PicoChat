package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.domain.ActionLog
import com.picochat.app.domain.AppSettings
import com.picochat.app.domain.SettingsCommands
import com.picochat.app.domain.SettingsCommands.Action
import com.picochat.app.ui.screens.settings.SettingsTabs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsCommandsTest {
    private fun read(t: String) = SettingsCommands.parse(t).requests.map { "${it.action} ${it.setting.id}" }

    @Test
    fun changesAndQuestions() {
        val cases = mapOf(
            "active le truc pour enlever la recherche sur internet" to "${Action.OFF} web",
            "Désactive la recherche web" to "${Action.OFF} web",
            "tu peux couper internet stp ?" to "${Action.OFF} web",
            "active la recherche internet" to "${Action.ON} web",
            "turn off web search" to "${Action.OFF} web",
            "desactiva la búsqueda web" to "${Action.OFF} web",
            "enlève les vibrations" to "${Action.OFF} haptic",
            "active le noir pur" to "${Action.ON} oled",
            "mets les questions suggérées" to "${Action.ON} followUps",
            "ne me demande plus, désactive la demande avant internet" to "${Action.OFF} webAsk",
            "désactive envoyer avec entrée" to "${Action.OFF} sendOnEnter",
            "où est le réglage de la langue ?" to "${Action.SHOW} language",
            "comment changer le thème" to "${Action.SHOW} theme",
            "mets le mode sombre" to "${Action.ON} theme",
            "how do I change the font?" to "${Action.SHOW} font",
            "où sont les clés API" to "${Action.SHOW} apikeys",
            "ne me dis plus ce que tu changes" to "${Action.OFF} sayActions",
            "dis-moi ce que tu fais" to "${Action.ON} sayActions",
            "où est la liste des discussions" to "${Action.SHOW} panels",
            "comment réduire la liste des discussions ?" to "${Action.SHOW} panels",
            "supprime toutes mes discussions" to "${Action.OFF} storage",
        )
        // Haptics only exist on phones.
        for ((text, expected) in cases.filterValues { "haptic" !in it }) {
            assertEquals(listOf(expected), read(text).takeLast(1), text)
        }
    }

    /** The Open button of the card must land where the setting is, not on the first sub-tab. */
    @Test
    fun everySettingNamesItsSubTab() {
        for (s in AppSettings.all) assertTrue(SettingsTabs.pages[s.page]?.contains(s.tab) ?: (s.tab == null), "${s.id}: ${s.page} ${s.tab}")
    }

    @Test
    fun otherMessagesStayForTheModel() {
        for (t in listOf(
            "comment enlever les notifications de mon téléphone Samsung",
            "Mes parents peuvent-ils quand même voir mes résultats scolaires ?",
            "où est la tour Eiffel ?",
            "comment changer la langue en Python",
            "arrête",
            "recherche sur internet les résultats de la NHL",
            "c'est quoi la température idéale d'un four",
            "active-toi un peu",
            "how to stop smoking",
            "écris un poème sur les notifications",
            "enlève la dernière phrase",
        )) assertEquals(emptyList(), read(t), t)
    }

    @Test
    fun aSecondRequestIsKeptForTheModel() {
        val p = SettingsCommands.parse("désactive la recherche web et explique-moi la photosynthèse")
        assertEquals(1, p.requests.size)
        assertTrue(p.rest)
        assertEquals(false, SettingsCommands.parse("désactive la recherche web, merci").rest)
        assertEquals(2, SettingsCommands.parse("active le noir pur et les titres automatiques").requests.size)
    }

    @Test
    fun theLogSaysWhatWasDoneAndWhy() {
        val log = ActionLog.of(
            listOf(
                ChatMessage(role = ChatRole.USER, text = "résume ce fichier", files = listOf("notes.txt")),
                ChatMessage(role = ChatRole.ASSISTANT, text = "Voilà.", memories = listOf("+ aime le thé")),
            ),
        )
        assertTrue("notes.txt" in log && "aime le thé" in log && "résume ce fichier" in log, log)
        for (t in listOf("qu'est-ce que tu as fait ?", "Pourquoi as-tu cherché ça ?", "what did you change?")) assertTrue(ActionLog.isAsked(t), t)
        for (t in listOf("qu'est-ce que tu penses de ça ?", "fais-le")) assertEquals(false, ActionLog.isAsked(t), t)
    }

    @Test
    fun blackThemeIsUnderstood() {
        for (t in listOf(
            "Active le thème noir OLED", "active le mode noir", "mets le thème OLED", "active le thème sombre OLED",
            "turn on the OLED black theme", "enable the pure black mode", "activa el tema negro",
        )) {
            assertEquals(listOf("${Action.ON} oled"), read(t), t)
        }
    }

    @Test
    fun aFalseDoneIsCaught() {
        assertEquals("oled", SettingsCommands.nearMiss("active le noir OLED de mon téléviseur")?.id)
        assertEquals(null, SettingsCommands.nearMiss("Active le thème noir OLED"))
        assertEquals(null, SettingsCommands.nearMiss("comment activer les notifications sur mon Samsung"))
        for (a in listOf("Thème noir OLED activé.", "J'ai désactivé les notifications.", "C'est fait !", "Dark mode is now enabled.", "I've turned it off.")) {
            assertTrue(SettingsCommands.claimsChange(a), a)
        }
        for (a in listOf("Pour l'activer, ouvrez les paramètres de votre téléviseur.", "Une fois le mode activé, l'écran consomme moins.", "You can enable it in the settings.")) {
            assertEquals(false, SettingsCommands.claimsChange(a), a)
        }
    }
}
