package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.domain.AutoChoice
import com.picochat.app.domain.ChatTopic
import com.picochat.app.domain.Continuation
import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MemoryTags
import com.picochat.app.domain.MessageKind
import com.picochat.app.domain.Repetition
import com.picochat.app.domain.WeakAnswer
import com.picochat.app.domain.WebIntent
import com.picochat.app.domain.withoutThoughts
import com.picochat.app.l10n.Strings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Messages that only make sense with the ones before them, and answers that are no answer. */
class ConversationTest {
    private fun talk(vararg texts: String) = texts.mapIndexed { i, t -> ChatMessage(role = if (i % 2 == 0) ChatRole.USER else ChatRole.ASSISTANT, text = t) }
    private val fortnite = talk("fait moi un tableau sur toutes les saions de forntite", "| Saison | Fortnite |\n| Saison 1 | Fortnite 2017 |\n| Saison 2 | Fortnite 2018 |")

    @Test
    fun checkIsAboutTheLastSubject() {
        for (q in listOf("verifie", "verifie les infos", "Vérifie tes infos stp", "t'es sûr ?", "are you sure?", "c'est vrai ?", "check that", "sources ?", "vérifie sur internet")) {
            assertEquals(MessageKind.CHECK, ChatTopic.kind(q, fortnite), q)
            assertTrue(WebIntent.needsWeb(q, fortnite), q)
            assertEquals("Saison Fortnite", WebIntent.query(q, fortnite), q)
        }
        assertFalse(WebIntent.needsWeb("vérifie"))
        val recipe = talk("fait une recette", "Voici une recette de **Ramen au poulet**, un plat complet.")
        assertEquals("recette Ramen poulet", WebIntent.query("verifie", recipe))
    }

    @Test
    fun correctionKeepsTheRequest() {
        val long = fortnite + talk("un vrai tableau", "Voici", "verifie les infos", "Actualités")
        assertEquals(MessageKind.CORRECTION, ChatTopic.kind("nan pour fortinite", long))
        val q = WebIntent.query("nan pour fortinite", long)
        assertTrue("nan" !in q.lowercase() && "Fortnite" in q && "Saison" in q, q)
        assertEquals("vidéo de cuisine", ChatTopic.corrected("non, je parle de vidéo de cuisine").removePrefix("de "))
        for (q2 in listOf("non merci", "oui", "ok super", "non")) assertFalse(WebIntent.needsWeb(q2, fortnite, always = true), q2)
    }

    @Test
    fun ordinaryQuestionsAreLeftAlone() {
        for (q in listOf("vérifie que 17 est un nombre premier", "comment vérifier mon solde bancaire ?", "écris moi un poème", "no country for old men c'est quoi ?", "Quelle est la capitale du Pérou ?")) {
            assertEquals(MessageKind.OTHER, ChatTopic.kind(q, fortnite), q)
        }
    }

    @Test
    fun unclearMessages() {
        for (q in listOf("?", "b", "bdb", "bf")) assertEquals(MessageKind.UNCLEAR, ChatTopic.kind(q, fortnite), q)
        assertEquals(MessageKind.OTHER, ChatTopic.kind("b", talk("quiz", "Réponse a, b ou c ?")))
        for (q in listOf("un vrai tableau", "plus court", "refais", "en anglais")) assertEquals(MessageKind.REWORK, ChatTopic.kind(q, fortnite), q)
    }

    @Test
    fun listsOfRealThingsAreLookedUp() {
        assertTrue(WebIntent.needsWeb("fait moi un tableau sur toutes les saions de forntite"))
        assertTrue(WebIntent.needsWeb("il est sortie quand le jeu", talk("fait un poeme sur fortnite", "Voici")))
        assertEquals("fortnite il est sortie quand le jeu", WebIntent.query("il est sortie quand le jeu", talk("fait un poeme sur fortnite", "Voici")))
        for (q in listOf("fais une liste de courses", "liste d'idées de cadeaux", "un tableau de mes notes : 12, 14", "fait une recette", "fait moi un poeme")) assertFalse(WebIntent.needsWeb(q), q)
    }

    @Test
    fun emptyPromisesAreWrittenAgain() {
        assertTrue(WeakAnswer.isWeak("ecrit moi un poeme", "Un poème pour toi ! 😊", emptyList()))
        assertTrue(WeakAnswer.isWeak("b", "Un poème pour toi ! 😊", talk("ecrit moi un poeme", "Un poème pour toi ! 😊")))
        assertTrue(WeakAnswer.isWeak("ecrit moi un poeme", "Sur quel sujet veux-tu ce poème ?", emptyList()))
        assertFalse(WeakAnswer.isWeak("écris un mail à mon patron", "Que veux-tu lui dire dans ce mail ?", emptyList()))
        assertFalse(WeakAnswer.isWeak("merci", "Avec plaisir !", talk("merci", "Avec plaisir !")))
        assertFalse(WeakAnswer.isWeak("fais un poème", "La mer danse\nLe vent la suit", emptyList()))
        val kept = WeakAnswer.withoutRepeats(talk("a", "Un poème !", "b", "Un poème !", "c", "Autre"))
        assertEquals(listOf("a", "b", "Un poème !", "c", "Autre"), kept.map { it.text })
    }

    @Test
    fun tablesThatRepeatThemselvesStop() {
        val head = "| Saison | Dates | Notes |\n| --- | --- | --- |\n"
        val looping = head + (1..12).joinToString("") { "| Saison $it | Mois $it | Introduction de la Zone Rouge, du mode IO. |\n" }
        val kept = looping.take(assertNotNull(Repetition.cut(looping)))
        assertTrue(kept.trimEnd().endsWith("|") && kept.lines().size < 10, kept)
        assertNull(Repetition.cut(head + (1..12).joinToString("") { "| Saison $it | Mois $it | Oui |\n" }))
    }

    @Test
    fun fileOfACutAnswerIsOpenedAgain() {
        val cut = FileOutput.adopt("```file:a.md\n| Saison 1 | x |\n| Saison", "un fichier")
        val base = Continuation.base(cut, unfinished = true)
        val whole = FileOutput.adopt(Continuation.join(base, "| Saison 2 | y |"), "un fichier")
        assertTrue("Saison 2" in FileOutput.extract(whole).single().content, whole)
        assertFalse(FileOutput.requested("fait moi un tableau sur les saisons"))
        assertTrue(FileOutput.requested("fais un fichier excel des saisons"))
    }

    @Test
    fun thoughtsAreHidden() {
        assertEquals("Salut", withoutThoughts("The user said hi.<channel|>Salut"))
        assertEquals("Salut", withoutThoughts("<|channel>thought\nhm<channel|>Salut"))
        assertEquals("", withoutThoughts("<|channel>thought\nhm"))
    }

    @Test
    fun photosAreFoundByTheApp() {
        assertEquals("tour Eiffel", AutoChoice.photo("montre moi une photo de la tour Eiffel stp"))
        assertEquals("Lyon", AutoChoice.photo("une image de Lyon"))
        for (q in listOf("décris l'image", "comment retoucher une photo de mariage dans Gimp et la partager ?", "bonjour")) assertEquals("", AutoChoice.photo(q), q)
    }

    @Test
    fun checkingARecipe() {
        val done = talk("fait une recette", "Voici une recette de crêpes classiques :\n\n**Ingrédients :**\n* 250 g de farine")
        assertTrue(WebIntent.needsWeb("verifie", done))
        assertTrue("crêpes" in WebIntent.query("verifie", done), WebIntent.query("verifie", done))
        assertTrue("Ingrédients" !in WebIntent.query("verifie", done))
        val asked = talk("fait une recette", "Quelle recette veux-tu faire ?")
        assertTrue(!WebIntent.needsWeb("verifie", asked))
        assertTrue(WeakAnswer.isWeak("fait une recette", "Quelle recette veux-tu faire ?", emptyList()))
    }

    @Test
    fun hardQuestions() {
        assertTrue(AutoChoice.isHard("Compare les avantages et inconvénients d'une voiture électrique et d'une essence pour 15000 km par an", emptyList()))
        for (q in listOf("salut", "capitale du Pérou ?", "écris un poème", "pourquoi ?")) assertFalse(AutoChoice.isHard(q, emptyList()), q)
    }

    /** Measured with Qwen3 0.6B: with this order, 4 poems out of 10 questions. Without it, 9. */
    @Test
    fun tinyModelsGetNoOrderToWrite() {
        fun note(small: Boolean) = CorePrompt.turnNote("ecrit moi un poeme", small, wantsFile = false, hasResults = false, guided = true)
        assertTrue("write it now" in note(small = false))
        assertFalse("write it now" in note(small = true))
    }

    @Test
    fun theWebIsNotUsedForTheChatItself() {
        // Each of these started a web search, and the pages found replaced the answer.
        val idle = listOf("donne moi 3 idees de repas pour ce soir", "je suis fatigué aujourd'hui", "ecris un message pour dire a mon prof que je serai absent demain", "I am tired today")
        for (q in idle) assertFalse(WebIntent.needsWeb(q, small = true, tiny = true), q)
        for (q in listOf("qui joue ce soir ?", "il pleut demain ?", "what is happening today?")) assertTrue(WebIntent.needsWeb(q), q)
        val recipe = talk("une idée de repas", "Des pâtes au thon.")
        assertFalse(WebIntent.needsWeb("combien de temps ca prend", recipe, small = true, tiny = true))
        // Only the tiniest models need help to say what a thing is.
        assertTrue(WebIntent.needsWeb("c'est quoi la photosynthese", small = true, tiny = true))
        assertFalse(WebIntent.needsWeb("c'est quoi la photosynthese", small = true))
    }

    @Test
    fun someMessagesDoNotNeedTheOthers() {
        for (q in listOf("merci", "salut !", "traduis \"je t'attends devant la gare\" en anglais")) assertTrue(WebIntent.standsAlone(q), q)
        for (q in listOf("oui", "et en plus simple", "traduis ta réponse en anglais", "merci mais explique la fin")) assertFalse(WebIntent.standsAlone(q), q)
        assertTrue(WebIntent.isNewText("raconte moi une blague"))
        assertFalse(WebIntent.isNewText("ecris un poeme sur ca"))
    }

    @Test
    fun aPassingStateIsNotAMemory() {
        for (f in listOf("fatigué aujourd'hui", "User is tired today")) assertTrue(MemoryTags.passing.containsMatchIn(f), f)
        assertFalse(MemoryTags.passing.containsMatchIn("habite à Lyon"))
    }

    @Test
    fun aTinyModelIsSpokenToInItsLanguage() {
        val before = Strings.englishName()
        try {
            Strings.setLanguage("fr")
            assertTrue(CorePrompt.build(small = true).startsWith("Tu es Pico"))
            assertEquals("", CorePrompt.turnNote("je suis fatigué aujourd'hui", small = true, wantsFile = false, hasResults = false))
            assertTrue("Answer in English" in CorePrompt.turnNote("what is the sun made of?", small = true, wantsFile = false, hasResults = false))
        } finally {
            Strings.setLanguage(when (before) { "French" -> "fr"; "Spanish" -> "es"; "German" -> "de"; else -> "en" })
        }
    }
}
