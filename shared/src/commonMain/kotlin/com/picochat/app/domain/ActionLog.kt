package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.util.text

/**
 * What the app did for the earlier messages of a chat, and for which request. The model only writes text: without this it
 * cannot say what was searched, changed or saved, and makes it up. Given only when the person asks about it, as a small
 * model talks about anything it is given.
 */
internal object ActionLog {
    private const val SHOWN = 6

    private val asked = Regex(
        "\\b(?:(?:qu'est[- ]ce que |pourquoi |comment )?tu (?:as|viens de|avais) (?:fait|change|modifie|touche|cherche|enregistre|retenu|utilise|ouvert)|" +
            "(?:qu'|pourquoi |ou )?as[- ]tu (?:fait|change|modifie|touche|cherche|enregistre|retenu|utilise|trouve)|qu'est[- ]ce que tu fais|" +
            "tu as (?:fait|cherche) quoi|d'ou (?:vient|viennent|sors?[- ]tu)|" +
            "what (?:did|have) you (?:do|done|change|search|save|use)|why did you|what are you doing|where did you (?:get|find)|" +
            "que (?:has )?(?:hecho|hiciste|buscado|cambiado)|por que (?:has|hiciste)|was hast du (?:gemacht|gesucht|geandert|gespeichert)|warum hast du)\\b",
    )

    fun isAsked(question: String): Boolean = asked.containsMatchIn(WebWords.fold(question).replace('’', '\''))

    /** One line per request that made the app act, the latest last. "" when it only wrote text. */
    fun of(previous: List<ChatMessage>): String {
        var request = ""
        val lines = mutableListOf<String>()
        for (m in previous) {
            if (m.role == ChatRole.USER) {
                request = m.text.lineSequence().first().take(100)
                if (m.files.isNotEmpty()) lines += "For \"$request\": read the files ${m.files.joinToString()}."
                continue
            }
            val done = buildList {
                if (m.sources.isNotEmpty()) {
                    add("searched the web and read ${m.sources.mapNotNull { it["domain"].text() }.distinct().take(4).joinToString()}")
                }
                m.cards.forEach { c ->
                    val name = c["id"].text()?.let(AppSettings::find)?.title?.invoke()
                    when {
                        c.cardType == SettingsCommands.CARD && name != null && c["was"] != null -> add("changed the setting \"$name\" (${m.text.lineSequence().first().take(100)})")
                        c.cardType == SettingsCommands.CARD && name != null -> add("showed the setting \"$name\"")
                        c.cardType == "calc" -> add("used the calculator")
                        c.cardType == "weather" -> add("got the weather from the internet")
                        c.cardType == "score" -> add("got sports scores from the internet")
                        c.cardType == "map" -> add("showed a map")
                    }
                }
                if (m.memories.isNotEmpty()) add("updated the memory: ${m.memories.joinToString()}")
            }
            if (done.isNotEmpty()) lines += "For \"$request\": ${done.joinToString("; ")}."
        }
        return lines.takeLast(SHOWN).joinToString("\n")
    }
}
