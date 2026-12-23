package com.picochat.app

import com.picochat.app.domain.messagesToDrop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PromptRoomTest {
    @Test
    fun nothingGoesWhileEverythingFits() {
        assertEquals(0, messagesToDrop(emptyList(), 100))
        assertEquals(0, messagesToDrop(listOf(40, 60), 100))
    }

    @Test
    fun whatStaysFits() {
        val sizes = List(40) { 30 + it % 7 * 20 }
        for (room in listOf(-50, 0, 10, 100, 333, 1000, 3000)) {
            val kept = sizes.drop(messagesToDrop(sizes, room))
            assertTrue(kept.sum() <= maxOf(room, 0), "room $room keeps ${kept.sum()}")
        }
    }

    @Test
    fun theStartOfThePromptStaysTheSameForSeveralTurns() {
        val sizes = List(60) { 50 }
        val starts = (1..60).map { messagesToDrop(sizes.take(it), 1000) }
        // Without blocks, the 40 turns past the limit would give 40 different starts.
        assertTrue(starts.distinct().size <= 8, starts.toString())
    }
}
