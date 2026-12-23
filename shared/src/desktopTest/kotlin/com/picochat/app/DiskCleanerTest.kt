package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.domain.DiskCleaner
import com.picochat.app.util.Disk
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class DiskCleanerTest {
    private fun file(folder: String, name: String) = File(Disk.dir(folder), name).apply { writeText("x") }

    @Test
    fun onlyWhatNothingUsesGoes() {
        val kept = file("generated", "kept.png")
        val lost = file("generated", "lost.png")
        val lens = file("files", "lens_1.png")
        val other = file("files", "other.txt")
        val shared = file("share", "report.pdf")

        DiskCleaner.run(emptyList())
        assertTrue(kept.exists() && lost.exists(), "an empty list of chats may be a loading problem")
        assertFalse(lens.exists() || shared.exists())

        val card = buildJsonObject {
            put("type", "genimg")
            put("path", "/an/old/folder/kept.png")
        }
        DiskCleaner.run(listOf(Conversation(messages = listOf(ChatMessage(role = ChatRole.ASSISTANT, cards = listOf(card))))))
        assertEquals(listOf(true, false, true), listOf(kept, lost, other).map { it.exists() })
        listOf(kept, other).forEach { it.delete() }
    }
}
