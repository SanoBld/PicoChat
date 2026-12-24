package com.picochat.app

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.model.Conversation
import com.picochat.app.ui.screens.chat.greetingKey
import com.picochat.app.ui.screens.chat.ideasFor
import com.picochat.app.ui.screens.chat.sourcesLabel
import com.picochat.app.ui.screens.home.chatSections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class EmptyChatTest {
    private val noon = LocalDateTime(2026, 12, 22, 12, 0)

    private fun chat(vararg questions: String) = Conversation(messages = questions.map { ChatMessage(role = ChatRole.USER, text = it) })

    @Test
    fun greetingFollowsTheHour() {
        assertEquals("greet_night", greetingKey(4))
        assertEquals("greet_morning", greetingKey(5))
        assertEquals("greet_afternoon", greetingKey(12))
        assertEquals("greet_evening", greetingKey(18))
        assertEquals("greet_night", greetingKey(23))
    }

    @Test
    fun ideasAreAtMostFourAndDifferent() {
        val facts = listOf("Lives by the sea in Brittany")
        for (day in 1..28) {
            val ideas = ideasFor(LocalDateTime(2026, 2, day, 9, 0), "Paris, France", listOf(chat("a")), facts, web = true)
            assertTrue(ideas.size in 1..4)
            assertEquals(ideas.size, ideas.map { it.text }.toSet().size)
        }
        assertTrue(ideasFor(noon, null, emptyList(), emptyList(), web = false).isNotEmpty())
    }

    @Test
    fun chatsAreListedByDayWithThePinnedOnesFirst() {
        fun at(iso: String, pinned: Boolean = false) = Conversation(id = iso, updatedAt = iso, pinned = pinned)
        val chats = listOf(at("2026-12-22T12:00:00Z"), at("2026-12-21T12:00:00Z"), at("2026-12-18T12:00:00Z"), at("2026-11-02T12:00:00Z", pinned = true), at("2026-11-01T12:00:00Z"))
        val sections = chatSections(chats, noon.date)
        assertEquals(listOf("chats_pinned", "chats_today", "chats_yesterday", "chats_week", "chats_older"), sections.map { it.first })
        assertEquals(chats.size, sections.sumOf { it.second.size })
        assertEquals("2026-11-02T12:00:00Z", sections.first().second.single().id)
    }

    @Test
    fun sourcesNameTwoSitesThenCountTheRest() {
        fun from(domain: String) = buildJsonObject { put("domain", JsonPrimitive(domain)) }
        assertEquals("a.org", sourcesLabel(listOf(from("a.org"))))
        assertEquals("a.org, b.org +1", sourcesLabel(listOf(from("a.org"), from("b.org"), from("c.org"))))
    }
}
