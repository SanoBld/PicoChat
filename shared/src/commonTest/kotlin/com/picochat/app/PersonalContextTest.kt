package com.picochat.app

import com.picochat.app.data.store.DEFAULT_SYSTEM_PROMPT
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs
import com.picochat.app.domain.PersonalContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PersonalContextTest {
    @AfterTest
    fun reset() {
        MemoryStore.clear()
        Prefs.userName.set("")
        Prefs.systemPrompt.set(DEFAULT_SYSTEM_PROMPT)
        Prefs.memoryEnabled.set(true)
    }

    @Test
    fun theNameIsSaidOnce() {
        Prefs.userName.set("Lea")
        MemoryStore.add("Name: Lea")
        MemoryStore.add("Likes chess")
        val c = PersonalContext.of(0)
        assertEquals("Lea", c.name)
        assertEquals(listOf("Likes chess"), c.facts)
        assertEquals("", c.instructions)
    }

    @Test
    fun aNewNameReplacesTheOldMemory() {
        Prefs.userName.set("Lea")
        MemoryStore.add("Name: Lea")
        PersonalContext.rename("Sam")
        assertEquals(listOf("Name: Sam"), MemoryStore.facts())
        PersonalContext.rename("")
        assertEquals(emptyList(), MemoryStore.facts())
    }

    @Test
    fun memoryOffKeepsOnlyTheInstructions() {
        Prefs.userName.set("Lea")
        MemoryStore.add("Likes chess")
        Prefs.systemPrompt.set("Be brief")
        Prefs.memoryEnabled.set(false)
        assertEquals(PersonalContext(instructions = "Be brief\nIn verse"), PersonalContext.of(0, chatInstructions = "In verse"))
    }

    @Test
    fun aRemovedMemoryComesBackInPlace() {
        MemoryStore.add("One fact")
        MemoryStore.add("Two facts")
        val item = MemoryStore.items.value.last()
        MemoryStore.remove(item.id)
        MemoryStore.restore(item, 1)
        assertEquals(listOf("One fact", "Two facts"), MemoryStore.facts())
    }
}
