package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage

/** Several answers to the same question: the one shown holds the others. */
object AnswerVersions {
    /** Older ones are dropped: a chat must stay quick to save and to sync. */
    private const val MAX = 8

    /** Every version, oldest first, with [m] at its place. */
    fun all(m: ChatMessage): List<ChatMessage> {
        val shown = m.copy(versions = emptyList(), versionAt = 0)
        return m.versions.toMutableList().apply { add(m.versionAt.coerceIn(0, size), shown) }
    }

    /** The answer [index] takes the place of [m]. The id does not change: it is still the same message of the chat. */
    fun show(m: ChatMessage, index: Int): ChatMessage {
        val list = all(m)
        val i = index.coerceIn(list.indices)
        return list[i].copy(id = m.id, images = m.images, versions = list.filterIndexed { k, _ -> k != i }, versionAt = i)
    }

    /** The versions to keep with the answer that replaces [old]. Empty answers and errors are not worth keeping. */
    fun before(old: ChatMessage?): List<ChatMessage> =
        if (old == null) emptyList() else all(old).filter { it.text.isNotBlank() || (it.cards.isNotEmpty() && !it.failed) }.takeLast(MAX - 1)
}
