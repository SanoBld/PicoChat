package com.picochat.app

import com.picochat.app.data.store.Project
import com.picochat.app.data.store.ProjectBundle
import com.picochat.app.data.store.ProjectFile
import com.picochat.app.data.store.ProjectStore
import com.picochat.app.domain.ProjectKnowledge
import com.picochat.app.util.firstSymbol
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The projects: what is kept, shared and given to the model. */
class ProjectsTest {
    @BeforeTest
    fun empty() = ProjectStore.clear()

    private fun school(): Project {
        val p = ProjectStore.create("Lycée")
        // Long enough that only passages fit
        ProjectStore.addText(p.id, "reglement.txt", (1..60).joinToString("\n") { "Article $it : la cantine ouvre à midi et ferme à quatorze heures." })
        ProjectStore.addText(p.id, "notes.txt", "Bulletin du trimestre.\nMathématiques : 15 sur 20.\nHistoire : 12 sur 20.")
        return ProjectStore.get(p.id)!!
    }

    @Test
    fun onlyThePassagesAboutTheQuestionAreGiven() {
        val p = school()
        val found = ProjectKnowledge.excerpts(p, "Quelle est ma note en mathématiques ?", 900)
        assertTrue("[notes.txt]" in found && "15 sur 20" in found, found)
        assertTrue(found.length <= 900, "${found.length}")
        assertEquals("", ProjectKnowledge.excerpts(p, "raconte une blague sur les pingouins", 900))
        assertTrue(ProjectKnowledge.excerpts(p, "résume le document", 900).isNotEmpty())
        // "and in history?" shares its words with the passage even without the question before
        assertTrue("12 sur 20" in ProjectKnowledge.excerpts(p, "et en histoire ?", 900))
        // Everything when it fits
        assertTrue("Article 60" in ProjectKnowledge.excerpts(p, "bonjour", 100_000))
    }

    @Test
    fun aFileSwitchedOffIsNotRead() {
        var p = school()
        ProjectStore.update(p.id) { it.copy(files = it.files.map { f -> if (f.name == "notes.txt") f.copy(enabled = false) else f }) }
        p = ProjectStore.get(p.id)!!
        assertFalse("15 sur 20" in ProjectKnowledge.excerpts(p, "ma note de mathématiques", 100_000))
    }

    @Test
    fun documentsAnswerBeforeTheWeb() {
        val p = school()
        assertTrue(ProjectKnowledge.answers(p, "à quelle heure ferme la cantine ?"))
        assertFalse(ProjectKnowledge.answers(p, "qui a gagné le match de hockey hier soir ?"))
    }

    @Test
    fun exportedProjectComesBackAsACopy() {
        val p = school()
        ProjectStore.update(p.id) { it.copy(instructions = "Réponds court.", memory = listOf("En terminale")) }
        val copy = assertNotNull(ProjectStore.import(assertNotNull(ProjectStore.export(p.id))))
        assertNotEquals(p.id, copy.id)
        assertEquals("Réponds court.", copy.instructions)
        assertEquals(listOf("En terminale"), copy.memory)
        assertTrue("15 sur 20" in ProjectKnowledge.whole(copy))
        ProjectStore.delete(p.id)
        assertTrue("15 sur 20" in ProjectKnowledge.whole(copy))
        assertNull(ProjectStore.import("not a zip".encodeToByteArray()))
    }

    @Test
    fun aProjectFromElsewhereStaysInItsFolder() {
        val bad = Project(id = "../../data", name = "x")
        assertFalse(ProjectStore.applyRemote(ProjectBundle(bad)))
        val badFile = Project(id = "ok1", name = "x", files = listOf(ProjectFile(id = "../../prefs", name = "f")))
        assertFalse(ProjectStore.applyRemote(ProjectBundle(badFile, mapOf("../../prefs" to "boom"))))
        val old = Project(id = "ok2", name = "ancien", updatedAt = "2026-01-01T00:00:00Z")
        assertTrue(ProjectStore.applyRemote(ProjectBundle(old)))
        assertFalse(ProjectStore.applyRemote(ProjectBundle(old.copy(name = "pareil"))))
        assertTrue(ProjectStore.applyRemote(ProjectBundle(old.copy(name = "récent", updatedAt = "2026-02-01T00:00:00Z"))))
        assertEquals("récent", ProjectStore.get("ok2")?.name)
    }

    @Test
    fun oneEmojiWhateverItIsMadeOf() {
        for (e in listOf("📚", "✍️", "👍🏽", "🇫🇷", "👨‍👩‍👧‍👦", "1️⃣", "A")) assertEquals(e, firstSymbol(" $e 🚀x"), e)
        assertEquals("", firstSymbol("   "))
    }
}
