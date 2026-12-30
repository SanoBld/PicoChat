package com.picochat.app

import com.picochat.app.platform.IncomingFiles
import com.picochat.app.platform.LaunchAction
import com.picochat.app.platform.LaunchLinks
import com.picochat.app.platform.SystemStartup
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LaunchTest {
    @Test
    fun linksAndOptions() {
        assertEquals(LaunchAction.NewChat, LaunchLinks.parse("picochat://new"))
        assertEquals(LaunchAction.Voice, LaunchLinks.parse("picochat:voice"))
        assertEquals(LaunchAction.Web, LaunchLinks.parse("picochat://web/"))
        assertEquals(LaunchAction.Voice, LaunchLinks.parse("--voice"))
        assertEquals(LaunchAction.Draft("Été & hiver ?"), LaunchLinks.parse("PicoChat://ask?q=%C3%89t%C3%A9+%26%20hiver%20%3F"))
        assertEquals(LaunchAction.Draft("100%"), LaunchLinks.parse("picochat://ask?q=100%"))
        assertNull(LaunchLinks.parse("picochat://delete"))
        assertNull(LaunchLinks.parse("--background"))
        assertNull(LaunchLinks.parse("/home/a/notes.txt"))
    }

    @Test
    fun incomingFilesAreReadAndTooBigOnesLeftOut() {
        val folder = File.createTempFile("pico", "").apply { delete(); mkdirs() }
        try {
            val notes = File(folder, "notes.txt").apply { writeText("bonjour") }
            val huge = File(folder, "huge.txt").apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(IncomingFiles.MAX_BYTES + 1) } }
            val read = IncomingFiles.read(listOf(folder.path, "${folder.path}/missing", huge.path, notes.path))
            assertEquals(listOf("notes.txt"), read.map { it.name })
            assertEquals("bonjour", read.single().bytes.decodeToString())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun startupEntriesQuoteThePath() {
        assertTrue("Exec=\"/opt/My Apps/PicoChat\" --background" in SystemStartup.desktopEntry("/opt/My Apps/PicoChat"))
        assertTrue("<string>/Apps/A &amp; B</string>" in SystemStartup.launchAgent("/Apps/A & B"))
    }
}
