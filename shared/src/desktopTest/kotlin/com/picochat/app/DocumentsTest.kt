package com.picochat.app

import com.picochat.app.domain.Attachments
import com.picochat.app.domain.DocEdit
import com.picochat.app.domain.FileConvert
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.Hunk
import com.picochat.app.domain.XmlNode
import com.picochat.app.domain.openPdfPages
import java.io.File
import kotlinx.coroutines.runBlocking
import com.picochat.app.ui.screens.files.Model3dTypes
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Documents made, read back and changed. PICO_DOCS_OUT=<folder> keeps the files to open them elsewhere. */
class DocumentsTest {
    private val doc = """
        # Rapport d'été

        Bonjour **le monde**, voici un ==passage surligné== et un [lien](https://example.com) & <balises>.

        ## Liste

        - premier
          - imbriqué
        1. un
        2. deux

        > Une citation

        | Produit | Prix |
        |---|---|
        | Café | 3 |
        | Thé vert | 4.5 |

        ```python
        print("salut")
        ```
    """.trimIndent()

    private val slides = "# Mon exposé\nPar Noham\n\n## Les planètes\n- Mercure\n- ==Vénus== est la plus chaude\n\n## Fin\nMerci"
    private val sheet = "# Sheet: Achats\nProduit,Prix,Quantité\nCafé,3,2\n==Thé==,4.5,1\nTotal,=SUM(B2:B3),\n# Sheet: Notes\na,b"

    private val samples = mapOf(
        "a.docx" to doc, "a.odt" to doc, "a.pdf" to doc, "a.rtf" to doc, "a.epub" to doc,
        "a.pptx" to slides, "a.odp" to slides, "a.xlsx" to sheet, "a.ods" to sheet,
    )

    private fun make(name: String): ByteArray {
        val bytes = assertNotNull(FileConvert.build(name, samples.getValue(name)), name)
        System.getenv("PICO_DOCS_OUT")?.let { File(it, name).apply { parentFile.mkdirs() }.writeBytes(bytes) }
        return bytes
    }

    private fun read(name: String, bytes: ByteArray) = assertNotNull(Attachments.read(name, bytes), name)

    @Test
    fun everyFormatIsReadBack() {
        for ((name, content) in samples) {
            val text = read(name, make(name))
            val words = if (content == doc) listOf("Rapport d'été", "le monde", "passage surligné", "premier", "imbriqué", "Thé vert", "salut")
            else if (content == slides) listOf("Mon exposé", "Mercure", "Vénus", "Merci") else listOf("Achats", "Café", "Thé", "4.5", "SUM", "Notes")
            words.forEach { assertContains(text, it, message = "$name: $text") }
        }
    }

    @Test
    fun structureSurvives() {
        val word = read("a.docx", make("a.docx"))
        listOf("# Rapport d'été", "## Liste", "**le monde**", "==passage surligné==", "- premier", "  - imbriqué", "| Café | 3 |")
            .forEach { assertContains(word, it, message = word) }
        assertContains(read("a.odt", make("a.odt")), "==passage surligné==")
        assertContains(read("a.epub", make("a.epub")), "==passage surligné==")
        assertContains(read("a.rtf", make("a.rtf")), "==passage surligné==")
        assertContains(read("a.xlsx", make("a.xlsx")), "=SUM(B2:B3)")
    }

    @Test
    fun changesInsideTheFile() {
        for (name in listOf("a.docx", "a.odt", "a.pptx", "a.odp")) {
            val old = if (name.endsWith("x") && name != "a.docx" || name == "a.odp") "Mercure" else "premier"
            val patched = assertNotNull(DocEdit.patch(name.substringAfter('.'), make(name), listOf(Hunk(old, "changé & <ok>"))), name)
            val text = read(name, patched)
            assertContains(text, "changé & <ok>", message = "$name: $text")
        }
        for (name in listOf("a.xlsx", "a.ods")) {
            val patched = assertNotNull(DocEdit.patch(name.substringAfter('.'), make(name), listOf(Hunk("Café\t3\t2", "Café\t3\t5"))), name)
            assertContains(read(name, patched), "Café\t3\t5")
        }
    }

    @Test
    fun highlightInsideAWordFile() {
        val patched = assertNotNull(DocEdit.patch("docx", make("a.docx"), listOf(Hunk("Bonjour", "==Bonjour=="))))
        val text = read("a.docx", patched)
        assertContains(text, "==Bonjour==", message = text)
        assertContains(text, "**le monde**", message = text)
        System.getenv("PICO_DOCS_OUT")?.let { File(it, "patched.docx").writeBytes(patched) }
    }

    @Test
    fun changesInTheText() {
        val hunks = DocEdit.hunks("<<<<<<< \nl'été\n=======\nl'hiver\n>>>>>>>\n<<<<<<<\nabsent\n=======\nx\n>>>>>>>")
        assertEquals(2, hunks.size)
        assertEquals("vive l'hiver" to 1, DocEdit.apply("vive l’été", hunks))
        assertEquals("==a== b ==a==" to 1, DocEdit.apply("a b a", listOf(Hunk("a", "==a=="))))
    }

    @Test
    fun blocksOfTheAnswer() {
        val answer = "Voici.\n```file:guide.md\n# Titre\n```bash\nls\n```\nfin\n```\nVoilà."
        assertEquals("# Titre\n```bash\nls\n```\nfin\n", FileOutput.extract(answer).single().content)
        val edit = FileOutput.edits("```edit:guide.docx\n<<<<<<<\na\n=======\nb\n>>>>>>>\n```").single()
        assertEquals("guide.docx", edit.name)
        assertEquals(listOf(Hunk("a", "b")), DocEdit.hunks(edit.body))
        assertEquals("expose.pptx", FileOutput.suggestName("fais-moi expose.pptx"))
        assertEquals("document.pptx", FileOutput.suggestName("fais un diaporama sur les volcans"))
    }

    @Test
    fun brokenXmlDoesNotFail() {
        val xml = "<?xml version=\"1.0\"?><a b=\"1>2\"><c/>x &amp; y<d></a>"
        assertEquals("x & y", XmlNode.parse(xml).text)
        XmlNode.parse("<<<>>> <a <b").write()
    }

    @Test
    fun pdfPagesAreDrawn() = runBlocking {
        val pages = assertNotNull(openPdfPages(make("a.pdf")))
        val image = assertNotNull(pages.page(0, 800))
        assertEquals(800, image.width, 2)
        pages.close()
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) = kotlin.test.assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "$actual")

    /** What the viewer shows in 3D can be attached: the file dialog used to refuse it without a word. */
    @Test
    fun objectsIn3dCanBeAttached() {
        for (type in Model3dTypes) assertTrue(type in Attachments.extensions, type)
        assertEquals("cube(5);", Attachments.read("table.scad", "cube(5);".encodeToByteArray()))
        assertTrue("3D object" in Attachments.read("a.stl", ByteArray(3000) { -1 }).orEmpty())
    }
}
