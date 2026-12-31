package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.domain.AnswerVersions
import com.picochat.app.domain.AutoCommands
import com.picochat.app.domain.ChatService
import com.picochat.app.domain.Continuation
import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.Effort
import com.picochat.app.domain.FileContext
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MemoryTags
import com.picochat.app.domain.PromptLibrary
import com.picochat.app.domain.Repetition
import com.picochat.app.domain.TextLanguage
import com.picochat.app.ui.components.MarkdownParser
import com.picochat.app.ui.components.MdBlock
import com.picochat.app.util.MathText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatToolsTest {
    @Test
    fun aPreviewHasNoCodeFences() {
        assertEquals("Voici :\nprint(1)", MarkdownParser.plain("Voici :\n```python\nprint(1)\n```"))
        assertEquals("notes.txt\nBonjour", MarkdownParser.plain("```file:notes.txt\nBonjour\n```"))
    }

    @Test
    fun commandsAreNotSeenInOrdinaryQuestions() {
        for (t in listOf(
            "Quel est le prix du Galaxy S25 Ultra ?", "Il faut au minimum 3 oeufs", "Mets au minimum 3 oeufs dans la recette", "C'est quoi le mode max ?",
            "What is deep research?", "the maximum speed of a car", "Quelle est la puissance maximale d'une prise", "un ultra trail en montagne",
        )) assertNull(AutoCommands.effort(t), t)
        for (t in listOf("mon lave-vaisselle en mode éco consomme combien", "passe mon iPhone en mode normal", "le mode max de ma clim est bruyant")) {
            assertNull(AutoCommands.effort(t), t)
        }
        assertEquals(Effort.ULTRA, AutoCommands.effort("passe en mode ultra"))
        assertEquals(Effort.ULTRA, AutoCommands.effort("Fais une recherche approfondie sur les volcans"))
        assertEquals(Effort.MAX, AutoCommands.effort("mets au max et explique la relativité"))
        assertEquals(Effort.MAX, AutoCommands.effort("go to max"))
        assertEquals(Effort.ECO, AutoCommands.effort("passe en éco"))
        assertEquals(Effort.BALANCED, AutoCommands.effort("mode normal"))
    }

    @Test
    fun onlyRealRequestsAreRemembered() {
        assertEquals("j'aime le thé", MemoryTags.rememberIntent("Retiens que j'aime le thé"))
        assertEquals("I like tea", MemoryTags.rememberIntent("save that I like tea"))
        assertEquals("mon code est 12", MemoryTags.rememberIntent("Note : mon code est 12"))
        for (t in listOf("Enregistre ce texte dans un fichier PDF", "Note cette rédaction sur 20", "save this as a PDF", "Remember when we met?")) {
            assertNull(MemoryTags.rememberIntent(t), t)
        }
    }

    @Test
    fun personalFacts() {
        assertEquals(listOf("Je m'appelle Léo", "J'habite à Lyon"), MemoryTags.personalFacts("Je m'appelle Léo et j'habite à Lyon."))
        assertEquals(listOf("My name is Ann", "I'm 31 years old"), MemoryTags.personalFacts("Hi! My name is Ann, I'm 31 years old"))
        assertEquals(listOf("Je suis allergique aux noix"), MemoryTags.personalFacts("Je suis allergique aux noix, propose un dîner"))
        for (t in listOf("Traduis : je m'appelle Léo", "Est-ce que j'habite à Lyon ?", "Write a haiku about rain", "Je suis fatigué", "Écris une histoire, je vis à Rome")) {
            assertEquals(emptyList(), MemoryTags.personalFacts(t), t)
        }
    }

    @Test
    fun versionsKeepTheirOrder() {
        fun answer(text: String) = ChatMessage(id = text, role = ChatRole.ASSISTANT, text = text)
        val first = AnswerVersions.before(answer("a"))
        val second = answer("b").copy(versions = first, versionAt = first.size)
        val third = answer("c").copy(versions = AnswerVersions.before(second), versionAt = 2)
        assertEquals(listOf("a", "b", "c"), AnswerVersions.all(third).map { it.text })
        val back = AnswerVersions.show(third, 0)
        assertEquals("a" to "c", back.text to back.id)
        assertEquals(listOf("a", "b", "c"), AnswerVersions.all(back).map { it.text })
        assertEquals("b", AnswerVersions.show(back, 1).text)
        assertEquals(emptyList(), AnswerVersions.before(answer("").copy(failed = true)))
    }

    @Test
    fun continuedAnswersAreJoined() {
        assertEquals("The cat is", Continuation.base("The cat is sle"))
        assertEquals("Done.", Continuation.base("Done."))
        assertEquals("The cat is sleeping", Continuation.join("The cat is", "sleeping"))
        assertEquals("The cat is sleeping", Continuation.join("The cat is", "The cat is sleeping"))
        assertEquals("a cat, then", Continuation.join("a cat", ", then"))
        assertEquals("```kotlin\nval a = 1\nval b = 2\n```", Continuation.join("```kotlin\nval a = 1", "```kotlin\nval b = 2\n```"))
    }

    @Test
    fun endlessRepetitionIsCut() {
        val once = "Je vous souhaite de bien vous reposer. "
        val looping = "Bonjour. " + once.repeat(6)
        val kept = looping.take(assertNotNull(Repetition.cut(looping)))
        assertTrue(kept.startsWith("Bonjour. Je vous") && kept.length < looping.length / 2)
        assertNull(Repetition.cut("Bonjour. " + once.repeat(2)))
        assertNull(Repetition.cut("| --- | --- | --- | --- ".repeat(9)))
        assertNull(Repetition.cut("```\n" + "print('hello world')\n".repeat(9)))
    }

    @Test
    fun filesOfAQuestionAreFoundAgain() {
        val context = "--- App action ---\nDone\n\n--- File: a b.txt ---\none\n\n--- draft ---\ntwo\n\n--- File: c.csv ---\nx,y\n\n--- Web results for \"q\" ---\n[1] page\n\n"
        val files = FileContext.read(context)
        assertEquals(listOf("a b.txt" to "one\n\n--- draft ---\ntwo", "c.csv" to "x,y"), files.map { it.name to it.text })
        assertEquals(files, FileContext.read(FileContext.write(files, 1000)))
        assertTrue(FileContext.read("--- Web results for \"File: x\" ---\n").isEmpty())
    }

    @Test
    fun plainBlocksBecomeTheFileAskedFor() {
        val made = FileOutput.adopt("Voici :\n```csv\nfruit,prix\npomme,2\n```", "Crée un fichier CSV avec 2 fruits")
        assertEquals("document.csv" to "fruit,prix\npomme,2\n", FileOutput.extract(made).single().let { it.name to it.content })
        assertEquals("mon budget.xlsx", FileOutput.extract("```file:mon budget.xlsx\na,b\n```").single().name)
        assertEquals(1, FileOutput.extract(FileOutput.adopt("```file:a.txt\nnot closed", "un fichier texte")).size)
        assertEquals("a,b\n1,2", FileOutput.extract(FileOutput.adopt("file:a.csv\na,b\n1,2", "un fichier csv")).single().content.trim())
        assertEquals("No file here", FileOutput.adopt("No file here", "un fichier texte"))
        assertEquals("notes.md", FileOutput.suggestName("écris notes.md"))
        assertEquals("document.docx", FileOutput.suggestName("fais-moi un CV"))
    }

    @Test
    fun languages() {
        assertEquals("French", TextLanguage.of("Donne-moi 3 idées de dîner rapides."))
        assertEquals("English", TextLanguage.of("Write a haiku about rain."))
        assertEquals("Spanish", TextLanguage.of("¿Cuál es la capital de Francia?"))
        assertEquals("German", TextLanguage.of("Wie ist das Wetter in der Stadt?"))
        assertNull(TextLanguage.of("OK"))
    }

    @Test
    fun smallModelsGetNoHiddenTag() {
        val prompt = CorePrompt.build(compact = true, small = true)
        assertFalse("[[" in prompt, prompt)
        assertTrue("[[calc" in CorePrompt.build(compact = true) && "[[search" in CorePrompt.build(canSearch = true))
        assertTrue("only for me" in CorePrompt.build(chatInstructions = "only for me"))
        assertTrue("table" in CorePrompt.turnNote("un fichier csv", small = true, wantsFile = true, hasResults = false))
        assertTrue("document.csv" in CorePrompt.turnNote("un fichier csv", small = false, guided = true, wantsFile = true, hasResults = false))
        assertFalse("French" in CorePrompt.turnNote("Traduis en anglais : il fait beau", small = true, wantsFile = false, hasResults = false))
        assertFalse("Today" in CorePrompt.turnNote("Traduis en anglais : Il fait beau aujourd'hui.", small = true, wantsFile = false, hasResults = false))
        assertTrue("in English" in CorePrompt.turnNote("Traduis en anglais : il fait beau", small = true, wantsFile = false, hasResults = false))
        assertTrue(Regex("Today is \\p{L}+di(manche)? \\d+ \\p{L}+ \\d{4}|Today is dimanche").containsMatchIn(CorePrompt.turnNote("Quel jour sommes-nous ?", small = true, wantsFile = false, hasResults = false)))
        assertEquals("", CorePrompt.turnNote("Bonjour", small = false, wantsFile = false, hasResults = false))
    }

    @Test
    fun formulas() {
        assertEquals("x² + √2", MathText.simplify("\\(x^2 + \\sqrt{2}\\)"))
        assertEquals("(a+b)/2 × π", MathText.simplify("\$\\frac{a+b}{2} \\times \\pi\$"))
        assertEquals("between $5 and $10", MathText.simplify("between $5 and $10"))
        assertEquals("`\$\\pi\$`", MathText.simplify("`\$\\pi\$`"))
        assertEquals("C:\\Users\\new", MathText.simplify("C:\\Users\\new"))
        assertEquals("H₂O at 20°", MathText.simplify("\\(\\text{H}_2\\text{O}\\) at \\(20^\\circ\\)"))
    }

    @Test
    fun nestedLists() {
        val blocks = MarkdownParser.parse("- a\n  - b\n    - c\n- d\n1. one\n   - x\n- [x] done\n- [ ] todo\n---\n* * text")
        assertEquals(
            listOf(
                MdBlock.Bullet("a"), MdBlock.Bullet("b", 1), MdBlock.Bullet("c", 2), MdBlock.Bullet("d"), MdBlock.Numbered("1", "one"), MdBlock.Bullet("x", 1),
                MdBlock.Bullet("done", checked = true), MdBlock.Bullet("todo", checked = false), MdBlock.Rule, MdBlock.Bullet("* text"),
            ),
            blocks,
        )
    }

    @Test
    fun promptCommands() {
        assertEquals("tr", PromptLibrary.command("/tr"))
        assertNull(PromptLibrary.command("a/b"))
        assertNull(PromptLibrary.command("/home/me\nis a folder"))
    }

    @Test
    fun suggestedQuestions() {
        assertEquals(listOf("How old is it?", "Who built it?"), ChatService.cleanQuestions("1. How old is it?\n- Who built it?\nHere you go"))
    }
}
