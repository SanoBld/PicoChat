package com.picochat.app

import com.picochat.app.domain.Attachments
import com.picochat.app.domain.FileConvert
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Files made by the app, read back by the app (and by the zip reader of the JDK). */
class FilesTest {
    private val text = "# Été à Lyon\n\nHello **bold** world & <tags>\n\n- first\n- second"

    private fun roundTrip(name: String, content: String): String {
        val bytes = assertNotNull(FileConvert.build(name, content), name)
        return assertNotNull(Attachments.fromBytes(name, bytes), name).text
    }

    @Test
    fun docx() {
        val read = roundTrip("a.docx", text)
        listOf("Été à Lyon", "bold", "& <tags>", "second").forEach { assertTrue(it in read, "$it not in $read") }
    }

    @Test
    fun xlsx() {
        val read = roundTrip("a.xlsx", "name,price\n\"Tea, green\",4.5\nCafé,3")
        listOf("name", "Tea, green", "4.5", "Café").forEach { assertTrue(it in read, "$it not in $read") }
    }

    @Test
    fun pdf() {
        val long = text + "\n\n" + (1..200).joinToString("\n\n") { "Paragraph number $it with some words" }
        val read = roundTrip("a.pdf", long)
        listOf("Été à Lyon", "bold", "second", "Paragraph number 200").forEach { assertTrue(it in read, "$it not in ${read.take(300)}") }
    }

    @Test
    fun officeFilesAreValidZips() {
        for (name in listOf("a.docx", "a.xlsx")) {
            val names = mutableListOf<String>()
            ZipInputStream(ByteArrayInputStream(FileConvert.build(name, text))).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    zip.readBytes() // checks the CRC
                    names += e.name
                }
            }
            assertTrue("[Content_Types].xml" in names, "$name: $names")
        }
    }

    @Test
    fun csv() = assertEquals(listOf(listOf("a", "b \"c\""), listOf("1", "2\n3")), FileConvert.parseCsv("a,\"b \"\"c\"\"\"\n1,\"2\n3\""))

    @Test
    fun unknownFilesAreRefused() {
        assertNull(Attachments.fromBytes("a.exe", byteArrayOf(1, 2)))
        assertNull(Attachments.fromBytes("a.docx", byteArrayOf(1, 2)))
        assertEquals("print(1)", Attachments.fromBytes("a.py", "print(1)".encodeToByteArray())?.text)
    }
}
