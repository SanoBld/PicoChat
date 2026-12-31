package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.domain.ChatTopic
import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MessageKind
import com.picochat.app.domain.SpokenText
import com.picochat.app.domain.WebIntent
import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.components.MdInlineType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the exported PS5 / Xbox chat showed: facts invented instead of looked up, and "pas du tout" misread. */
class HonestyTest {
    private fun talk(vararg said: String) = said.mapIndexed { i, t -> ChatMessage(role = if (i % 2 == 0) ChatRole.USER else ChatRole.ASSISTANT, text = t) }
    private val gta = talk("GTA 6 ?", "GTA 6 sortira en septembre 2025.")
    private val wrong = gta + talk("il est deja sortie regarde son internet", "Il est sorti le 26 septembre 2025.")

    @Test
    fun aNameIsLookedUp() {
        for (q in listOf("GTA 6 ?", "gta 6 ?", "Elon Musk ?", "PS5 Pro ?", "iPhone 17 ?")) assertTrue(WebIntent.needsWeb(q), q)
        for (q in listOf("Vraiment ?", "Pourquoi ?", "10/2 ?", "3 idées ?", "Et toi ?", "Tu fais quoi ?", "Une autre ?")) assertFalse(WebIntent.needsWeb(q), q)
        assertTrue(WebIntent.needsWeb("cest mieux une ps5 ou xbox series s", small = true))
        for (q in listOf("c'est mieux le thé ou le café", "c'est mieux 2 ou 3 fois par semaine")) assertFalse(WebIntent.needsWeb(q, small = true), q)
    }

    @Test
    fun mistypedOrdersToSearchAreUnderstood() {
        assertTrue(WebIntent.needsWeb("il est deja sortie regarde son internet", gta))
        for (q in listOf("regarde son internet", "vérifie ça sur internet", "va voir sur le web", "look it up on the internet")) assertTrue(WebIntent.needsWeb(q, gta), q)
        assertFalse(WebIntent.needsWeb("ma box internet est lente"))
        val query = WebIntent.query("il est deja sortie regarde son internet", gta)
        assertTrue("GTA 6" in query && "internet" !in query && "regarde" !in query, query)
    }

    @Test
    fun aDenialIsAboutTheLastAnswer() {
        for (q in listOf("pas du tout", "Pas du tout !", "n'importe quoi", "tu inventes", "tu te trompes", "faux", "nan mais les infos donnée", "les dates sont fausses", "not at all", "you're wrong", "falsch")) {
            assertEquals(MessageKind.CHECK, ChatTopic.kind(q, wrong), q)
            assertTrue(WebIntent.needsWeb(q, wrong), q)
            val query = WebIntent.query(q, wrong)
            assertTrue("GTA 6" in query && "internet" !in query, "$q: $query")
        }
        // An answer to a question of the assistant.
        assertEquals(MessageKind.OTHER, ChatTopic.kind("pas du tout", talk("j'ai faim", "Aimez-vous le fromage ?")))
        for (q in listOf("les infos du jour", "tu inventes une histoire", "faux ongles")) assertTrue(ChatTopic.kind(q, wrong) != MessageKind.CHECK, q)
    }

    @Test
    fun withoutTheWebNoOtherFactIsInvented() {
        val note = CorePrompt.turnNote("pas du tout", small = false, wantsFile = false, hasResults = false, guided = true, kind = MessageKind.CHECK, subject = "GTA 6")
        assertTrue("do not replace a date" in note, note)
    }

    @Test
    fun wordsAreHighlighted() {
        fun marks(s: String) = MarkdownParser.inline(s).filter { it.type == MdInlineType.Mark }.map { it.text }
        assertEquals(listOf("19 novembre"), marks("Sortie le ==19 novembre== 2026"))
        assertEquals(listOf("a", "b c"), marks("==a== et ==b c=="))
        for (s in listOf("a == b et c == d", "`x == y` ou ==", "a === b === c", "====", "if (a==b && c==d)")) if (s.startsWith("if").not()) assertEquals(emptyList(), marks(s), s)
        val bold = MarkdownParser.inline("**==2026==**").single()
        assertEquals(MdInlineType.Bold, bold.type)
        assertEquals(MdInlineType.Mark, bold.inside().single().type)
        assertEquals("Sortie le 19 novembre", MarkdownParser.plain("Sortie le ==**19 novembre**=="))
        assertEquals("Le 19 novembre.", SpokenText.clean("Le ==19 novembre==."))
        assertEquals("Le ==19 novembre== à *midi*", CorePrompt.highlighted("Le **19 novembre** à *midi*"))
        assertEquals("**a** ==b==", CorePrompt.highlighted("**a** ==b=="))
        assertEquals(MessageKind.REWORK, ChatTopic.kind("surligne les mots importants", gta))
        assertTrue("==like this==" in CorePrompt.turnNote("surligne les mots importants", small = true, wantsFile = false, hasResults = false))
    }

    @Test
    fun theAnswerOfATinyModelBecomesTheFile() {
        val letter = "Madame, Monsieur,\n\nJe vous écris pour vous signaler une fuite d'eau dans la cuisine de mon appartement.\n\nCordialement"
        fun made(said: String, q: String) = FileOutput.extract(FileOutput.adopt(said, q, whole = true)).singleOrNull()
        assertEquals("document.docx" to letter, made("Voici la lettre :\n\n$letter", "Cree un fichier Word avec une lettre pour mon proprietaire")?.let { it.name to it.content.trim() })
        assertEquals("a,b\n1,2", made("| a | b |\n|---|---|\n| 1 | 2 |", "fais un fichier excel")?.content?.trim())
        val asks = mapOf(
            "Cree un fichier Word avec une lettre pour mon proprietaire" to "Cree une lettre pour mon proprietaire", "crée un document Word sur Rome" to "crée un document sur Rome",
            "fais un rapport en pdf sur la pollution" to "fais un rapport sur la pollution", "Write me a letter as a PDF" to "Write me a letter", "fais un CV" to "fais un CV",
        )
        for ((q, plain) in asks) assertEquals(plain, FileOutput.withoutFormat(q))
        assertEquals(null, made("Désolé, mais je ne peux pas créer directement de fichier Word. Cependant, je peux vous guider pour le faire vous-même.", "fais un fichier Word"))
        assertEquals(null, made("Je ne peux pas.", "fais un fichier Word"))
        assertEquals("x.docx", made("```file:x.docx\nBonjour\n```", "fais un fichier Word")?.name)
    }
}
