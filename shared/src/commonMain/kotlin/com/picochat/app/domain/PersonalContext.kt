package com.picochat.app.domain

import com.picochat.app.data.cloud.CloudModel
import com.picochat.app.data.store.DEFAULT_SYSTEM_PROMPT
import com.picochat.app.data.store.MemoryStore
import com.picochat.app.data.store.Prefs

/**
 * What the AI is told about the person: the prompt is written from it, and the app shows it as it is
 * (Memory > Personal context).
 */
data class PersonalContext(
    /** "" when unknown or not shared. */
    val name: String = "",
    /** The memories sent, oldest first. */
    val facts: List<String> = emptyList(),
    /** How the person wants to be answered, "" for none. */
    val instructions: String = "",
) {
    companion object {
        /** The fact the introduction saves for the name. */
        const val NAME_FACT = "Name: "

        /** The instructions the person wrote, "" when they are the built-in ones. */
        fun ownInstructions(): String = Prefs.systemPrompt.value.trim().takeIf { it != DEFAULT_SYSTEM_PROMPT }.orEmpty()

        /**
         * [memories] is how many facts are given, 0 = all. A [cloud] AI only gets the memory when Settings > Cloud AI
         * allows it. [shareMemory] is false in a project that keeps the memory out.
         */
        fun of(memories: Int, cloud: CloudModel? = null, chatInstructions: String = "", shareMemory: Boolean = true): PersonalContext {
            val asked = listOf(ownInstructions(), chatInstructions.trim()).filter { it.isNotEmpty() }.joinToString("\n")
            if (!shareMemory || !Prefs.memoryEnabled.value || (cloud != null && !Prefs.cloudCtxMemory.value)) {
                return PersonalContext(instructions = asked)
            }
            val name = Prefs.userName.value.trim()
            // The name has its own line: the same as a memory would be said twice.
            val facts = MemoryStore.recent(memories).asReversed().filterNot { name.isNotEmpty() && it.equals(NAME_FACT + name, ignoreCase = true) }
            return PersonalContext(name, facts, asked)
        }

        /** Saves the name, and the memory that repeats it: an old one would contradict the new name. */
        fun rename(name: String) {
            val old = Prefs.userName.value.trim()
            val new = name.trim()
            if (old == new) return
            Prefs.userName.set(new)
            val item = MemoryStore.items.value.firstOrNull { old.isNotEmpty() && it.text.equals(NAME_FACT + old, ignoreCase = true) } ?: return
            if (new.isEmpty() || !MemoryStore.edit(item.id, NAME_FACT + new)) MemoryStore.remove(item.id)
        }
    }
}
