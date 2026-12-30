package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole

/**
 * Finds answers that are no answer. A small model that said "Un poème pour toi !" once copies it from the conversation at every
 * message after that: such answers are written again without the conversation, and repeated ones are not shown to the model.
 */
internal object WeakAnswer {
    private const val ANNOUNCE = 110
    private const val ASKING = 220
    private const val SHORT = 12
    private val text = Regex(
        "^(?:(?:salut|bonjour|hello|hi|ok|stp|please|et|maintenant|now)[\\s,!]+)*(?:(?:tu )?(?:peux|pourrais)[ -]?(?:tu )?|can you |could you |puedes |kannst du )?(?:me |m')?" +
            "(?:re)?(?:ecri[stvre]*|redige[rz]?|compose[rz]?|invente[rz]?|raconte[rz]?|fai[st]|faire|donne[rz]?|cree[rz]?|genere[rz]?|write|make|tell|create|give|" +
            "escribe|haz|cuenta|crea|schreib|mach|erzahl|erstell)\\w*(?:[ -](?:moi|me|mir))?\\s.{0,40}" +
            "\\b(?:poe?me|blague|devinette|message|sms|histoire|conte|chanson|recette|mail|email|lettre|texte|article|discours|tableau|liste|plan|programme|resume|dialogue|" +
            "poem|joke|riddle|story|song|recipe|letter|text|speech|table|list|summary|poema|historia|cuento|cancion|receta|carta|tabla|gedicht|geschichte|lied|rezept|brief|tabelle)s?\\b",
    )

    private fun plain(s: String) = WebWords.fold(s).filter { it.isLetterOrDigit() }

    /** True when [answer] must be written again. [previous]: the messages before the question. */
    fun isWeak(question: String, answer: String, previous: List<ChatMessage>): Boolean {
        val a = plain(answer)
        if (a.length < SHORT) return false // "Oui" twice is fine
        // "Voici ta recette !" or "Quelle recette veux-tu ?" instead of a recipe.
        val limit = if (!answer.trim().endsWith('?')) ANNOUNCE else if (canChoose(question)) ASKING else 0
        if (asksText(question) && answer.trim().length < limit && '\n' !in answer.trim()) return true
        val last = previous.lastOrNull { it.role == ChatRole.ASSISTANT } ?: return false
        val asked = previous.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
        // The same short answer to the same words ("merci", "merci") is fine.
        return plain(last.text) == a && (a.length > 40 || plain(asked) != plain(question) || asksText(question))
    }

    /** The message asks for something to write: a poem, a recipe, a table. */
    fun asksText(question: String): Boolean = text.containsMatchIn(WebWords.fold(question).trim())

    private val details = Regex("\\b(?:messages?|sms|mails?|emails?|lettres?|letter|carta|brief|resume[rz]?|summary|resumen|textes?|text|texto|discours|speech|plan|plans)\\b")

    /** A poem or a recipe can be about anything. A letter or a summary cannot: asking what it is about is a good answer. */
    fun canChoose(question: String): Boolean = asksText(question) && !details.containsMatchIn(WebWords.fold(question))

    /** [messages] with each answer that comes back only once, the last time. The questions stay: they can hold facts. */
    fun withoutRepeats(messages: List<ChatMessage>): List<ChatMessage> {
        val seen = mutableSetOf<String>()
        val drop = mutableSetOf<Int>()
        for (i in messages.indices.reversed()) {
            val m = messages[i]
            if (m.role != ChatRole.ASSISTANT || seen.add(plain(m.text))) continue
            drop += i
        }
        return if (drop.isEmpty()) messages else messages.filterIndexed { i, _ -> i !in drop }
    }
}
