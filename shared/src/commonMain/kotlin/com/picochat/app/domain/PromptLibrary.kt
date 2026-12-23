package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.util.newId
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** A ready-made request: [text] goes in the message field, the person adds their own text after it. */
@Serializable
data class SavedPrompt(val id: String = newId(), val title: String, val text: String)

/** Prompts of the app and of the person, opened with "/" in the message field. */
object PromptLibrary {
    /** Names of the texts "qp_<name>" (title) and "qp_<name>_p" (prompt). */
    val builtIn: List<String> = listOf("summarize", "translate", "fix", "rewrite", "explain", "mail", "ideas", "plan", "compare", "quiz", "code")
    private val serializer = ListSerializer(SavedPrompt.serializer())

    fun own(): List<SavedPrompt> =
        Prefs.savedPrompts.value.takeIf { it.isNotEmpty() }?.let { runCatching { AppJson.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    /** The person's own first. */
    fun all(): List<SavedPrompt> = own() + builtIn.map { SavedPrompt("builtin:$it", tr("qp_$it"), tr("qp_${it}_p")) }

    fun isOwn(p: SavedPrompt): Boolean = !p.id.startsWith("builtin:")

    fun save(p: SavedPrompt) {
        val list = own()
        store(if (list.any { it.id == p.id }) list.map { if (it.id == p.id) p else it } else listOf(p) + list)
    }

    fun delete(id: String) = store(own().filterNot { it.id == id })

    private fun store(list: List<SavedPrompt>) = Prefs.savedPrompts.set(if (list.isEmpty()) "" else AppJson.encodeToString(serializer, list))

    /** What is typed after "/", or null when the message is not a command. "/tr" finds "Translate". */
    fun command(text: String): String? = text.takeIf { it.startsWith('/') && it.length <= 30 && '\n' !in it }?.drop(1)

    fun search(query: String): List<SavedPrompt> {
        val q = WebWords.fold(query.trim())
        val list = all()
        if (q.isEmpty()) return list
        val (first, others) = list.partition { WebWords.fold(it.title).startsWith(q) }
        return first + others.filter { p -> WebWords.fold(p.title).split(' ', '\'').any { it.startsWith(q) } }
    }
}
