package com.picochat.app

import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.SpeechFilter
import com.picochat.app.domain.SpokenText
import com.picochat.app.domain.TurnEnd
import com.picochat.app.domain.VoiceCommands
import com.picochat.app.domain.nextSentence
import com.picochat.app.domain.speakable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceTalkTest {
    @Test
    fun turnEndsSoonerAfterAFullSentence() {
        assertTrue(TurnEnd.wait("Quelle heure est-il ?") < TurnEnd.wait("Quelle heure est-il"))
        for (open in listOf("Je voudrais savoir si", "Je veux du pain et.", "I would like to", "Quiero un café y", "Ich möchte mit", "Attends...", "Lundi,")) {
            assertTrue(TurnEnd.wait(open) > 1500, open)
        }
    }

    @Test
    fun noiseIsNotSpeech() {
        for (noise in listOf("[Musique]", "(rires)", "♪♪", "Sous-titres réalisés par la communauté d'Amara.org", "Thanks for watching!", "...")) {
            assertEquals("", SpeechFilter.clean(noise), noise)
        }
        assertEquals("Bonjour Pico.", SpeechFilter.clean("[Musique] Bonjour  Pico."))
        assertEquals("Donne-moi l'heure.", SpeechFilter.clean("Donne - moi l'heure ."))
        assertEquals("How a black hole works.", SpeechFilter.clean("How a black hole works. How a black hole works. How a black"))
        assertEquals("Non non", SpeechFilter.clean("Non non"))
    }

    @Test
    fun ownVoiceIsNotTheAnswerOfThePerson() {
        val spoken = "La tour Eiffel mesure 330 mètres. Elle a été construite en 1889."
        assertTrue(SpeechFilter.isEcho("la tour Eiffel mesure 330 mètre", spoken))
        assertFalse(SpeechFilter.isEcho("Attends, et celle de Londres ?", spoken))
        assertFalse(SpeechFilter.isEcho("Stop", spoken))
    }

    @Test
    fun goodbyeOnlyAlone() {
        for (bye in listOf("Au revoir.", "Stop !", "Merci, c'est tout.", "That's all, thanks", "Tschüss!", "Adiós")) assertTrue(VoiceCommands.isGoodbye(bye), bye)
        for (other in listOf("Comment dit-on au revoir en japonais ?", "Stop smoking tips", "Bonjour")) assertFalse(VoiceCommands.isGoodbye(other), other)
    }

    @Test
    fun speechStartsBeforeTheEndOfALongFirstSentence() {
        val text = "Oui, bien sûr je peux t'aider, il suffit de "
        assertEquals("Oui, bien sûr je peux t'aider,", nextSentence(text, finished = false, first = true))
        assertNull(nextSentence(text, finished = false))
        assertNull(nextSentence("Demande à M. Dupont ou au Dr. House", finished = false))
        assertNull(nextSentence("\n1. Ouvre", finished = false))
        assertEquals("Titre\n", nextSentence("Titre\nSuite", finished = false))
        assertEquals("Il a dit 12.", nextSentence("Il a dit 12. Puis", finished = false))
    }

    @Test
    fun codeIsNeverSaidEvenHalfWritten() {
        assertEquals("Voici : ", speakable("Voici : ```kotlin\nval a = 1. Et"))
        assertEquals("Voici :   Fin.", speakable("Voici : ```kotlin\nval a = 1\n``` Fin."))
    }

    @Test
    fun symbolsAreSaidWithWords() {
        assertEquals("Il fait 25 degrés et 80 pour cent d'humidité.", SpokenText.clean("Il fait **25 °C** et 80% d'humidité.", "fr"))
        assertEquals("Le train part à 14 heures 30 et roule à 300 kilomètres heure.", SpokenText.clean("Le train part à 14h30 et roule à 300 km/h.", "fr"))
        assertEquals("It costs 20 dollars or 18 euros.", SpokenText.clean("It costs $20 or 18€.", "en"))
        assertEquals("12 fois 8 égale 96", SpokenText.clean("12 × 8 = 96", "fr"))
        assertEquals("Es sind 5 Kilometer.", SpokenText.clean("Es sind 5 km.", "de"))
        assertEquals("Un cable de 3 metros cuadrados", SpokenText.clean("Un cable de 3 m²", "es"))
        assertEquals("5 kmart", SpokenText.clean("5 kmart", "en"))
    }

    @Test
    fun listsHavePauses() {
        assertEquals("Courses. pommes. poires", SpokenText.clean("## Courses\n- pommes\n- poires", "fr"))
        assertEquals("Ville, Prix. Paris, 10", SpokenText.clean("| Ville | Prix |\n|---|---|\n| Paris | 10 |", "fr"))
    }

    @Test
    fun spokenAnswersAreAskedForOnlyInAConversation() {
        for (small in listOf(true, false)) {
            fun note(spoken: Boolean) = CorePrompt.turnNote("Raconte une blague", small, wantsFile = false, hasResults = false, spoken = spoken)
            assertTrue("read out loud" in note(true))
            assertFalse("read out loud" in note(false))
        }
    }
}
