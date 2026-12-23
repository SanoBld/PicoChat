package com.picochat.app

import com.picochat.app.domain.NotifService
import com.picochat.app.platform.AppShare
import com.picochat.app.platform.NotifAction
import com.picochat.app.platform.NotifId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NotificationsTest {
    @Test
    fun answersAreShownWithoutMarkdown() {
        assertEquals("Title\nBold and code\nitem\na link", NotifService.plainText("## Title\n**Bold** and `code`\n- item\n[a link](https://example.org)\n"))
        assertEquals("It rains today.", NotifService.plainText("It rains today ([meteo.fr](https://meteo.fr/x))."))
    }

    @Test
    fun everyDownloadHasItsOwnId() {
        val a = NotifId.of("Qwen/Qwen3-0.6B-GGUF/Qwen3-0.6B-Q4_K_M.gguf")
        assertEquals(a, NotifId.of("Qwen/Qwen3-0.6B-GGUF/Qwen3-0.6B-Q4_K_M.gguf"))
        assertNotEquals(a, NotifId.of("voice:fr"))
        // Android multiplies it by 8 to number the buttons
        for (key in listOf("", "voice:fr", "a".repeat(300))) assertTrue(NotifId.of(key) in 10_000..Int.MAX_VALUE / 8 - 1)
    }

    @Test
    fun buttonsAreFoundByTheirId() {
        for (a in NotifAction.entries) assertEquals(a, NotifAction.of(a.id))
        assertEquals(null, NotifAction.of(null))
    }

    @Test
    fun sharedFilesHaveTheirType() {
        assertEquals("text/csv", AppShare.mimeOf("Budget.CSV"))
        assertEquals("application/octet-stream", AppShare.mimeOf("noextension"))
    }
}
