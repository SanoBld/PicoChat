package com.picochat.app.domain

import com.picochat.app.data.store.MemoryStore

/**
 * Hidden tags the model writes in its answer: [[memory: fact]], [[update: old => new]], [[forget: fact]]
 * (and <remember>fact</remember>, from earlier versions). Also hides the other tools' tags from the text shown.
 */
object MemoryTags {
    private const val OPEN = "<remember>"
    private val dotAll = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    private val old = Regex("<remember>(.*?)</remember>", dotAll)
    private val tag = Regex("\\[{1,2}(memory|forget|update):\\s*(.*?)\\]{1,2}", dotAll)
    private val otherTags = Regex("\\[\\[(?:map-(?:point|route|clear)|search:|imagine:|calc:)[^\\]]*\\]\\]", RegexOption.IGNORE_CASE)
    private val openings = listOf("[[memory:", "[[forget:", "[[update:", "[[map-", "[[image:", "[[search:", "[[imagine:", "[[calc:")

    /** Text without the tags, plus the facts found in them. */
    fun extract(text: String): Pair<String, List<String>> {
        val facts = (old.findAll(text).map { it.groupValues[1] } + tag.findAll(text).filter { it.isKind("memory") }.map { it.groupValues[2] })
            .map { it.trim() }.filter { it.length in 3..300 }.toList()
        return hide(text) to facts
    }

    private fun MatchResult.isKind(kind: String) = groupValues[1].equals(kind, ignoreCase = true)

    /** Removes complete tags and an unfinished one at the end (while the answer is streaming). */
    fun hide(text: String): String {
        var s = text.replace(old, "").replace(tag, "").replace(otherTags, "")
        val open = s.lastIndexOf(OPEN, ignoreCase = true)
        if (open >= 0) {
            s = s.substring(0, open)
        } else {
            val lt = s.lastIndexOf('<')
            if (lt >= 0 && OPEN.startsWith(s.substring(lt).lowercase())) s = s.substring(0, lt)
        }
        val bracket = s.lastIndexOf("[[")
        if (bracket >= 0) {
            val tail = s.substring(bracket).lowercase()
            if ("]]" !in tail && openings.any { it.startsWith(tail) || tail.startsWith(it) }) s = s.substring(0, bracket)
        }
        // A lone "[" may be the start of a tag: wait for the next character.
        return s.trimEnd().removeSuffix("[").trimEnd()
    }

    /** Runs the tags of an answer. Returns short lines for the chip: "+ fact", "− fact", "✎ old → new". */
    fun harvest(answer: String, userText: String, hadFiles: Boolean): List<String> {
        val events = mutableListOf<String>()
        val found = old.findAll(answer).map { "memory" to it.groupValues[1] } +
            tag.findAll(answer).map { it.groupValues[1].lowercase() to it.groupValues[2] }
        for ((kind, body) in found) {
            val f = body.trim()
            if (f.isEmpty() || f == "..." || '<' in f || f.contains("short fact", ignoreCase = true)) continue
            when (kind) {
                "memory" -> {
                    val fromTask = hadFiles && fileLike.containsMatchIn(f)
                    if (f.length <= 160 && !fromTask && grounded(f, userText) && MemoryStore.add(f)) events += "+ $f"
                }
                // Only when the person really asked to forget something.
                "forget" -> if (askedToForget.containsMatchIn(userText)) MemoryStore.forget(f).forEach { events += "− $it" }
                "update" -> {
                    val parts = f.split("=>").map { it.trim() }
                    if (parts.size == 2 && grounded(parts[1], userText) && MemoryStore.replace(parts[0], parts[1])) {
                        events += "✎ ${parts[0]} → ${parts[1]}"
                    }
                }
            }
        }
        return events
    }

    /**
     * The fact must come from what the person wrote: at least half of its words are in the message.
     * This blocks invented facts and things taken from files or web pages.
     */
    internal fun grounded(fact: String, userText: String): Boolean {
        val words = MemoryStore.words(fact)
        val u = userText.lowercase()
        if (words.isEmpty()) return u.contains(fact.lowercase())
        return words.count { it in u } >= (words.size + 1) / 2
    }

    private val fileLike = Regex(
        "\\.(pdf|docx?|xlsx?|pptx?|txt|csv|png|jpe?g|zip)\\b|\\b(pdf|fichier|file|document)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val askedToForget = Regex("oubli|forget|vergiss|olvida|supprim|efface|enl[eè]ve|retire|delete|remove|l[öo]sch", RegexOption.IGNORE_CASE)

    // ---- Typed by the person: done by the app itself (small models are unreliable)

    private val rememberA = Regex(
        "^\\s*(?:please\\s+|stp\\s+|s'il te pla[iî]t\\s+)?(?:enregistre|retiens|rappelle[- ]toi|souviens[- ]toi|m[ée]morise|note|" +
            "remember|save|memorize|merk dir|speichere|recuerda|guarda)\\b[\\s,:]*(?:que|that|dass|qu'|:)?\\s*(.+)$",
        dotAll,
    )
    private val forgetA = Regex("^\\s*(?:oublie|oubliez|forget|vergiss|olvida)\\b[\\s,:]*(?:que|that|dass|qu'|:)?\\s*(.+)$", dotAll)
    private val forgetB = Regex(
        "^\\s*(?:supprime|efface|retire|enl[eè]ve|delete|remove|l[öo]sche)\\s+(.+?)\\s+(?:de|from|aus|din)\\s+" +
            "(?:ta|ma|la|your|the|deiner|der)\\s+(?:m[ée]moire|memory|ged[äa]chtnis)\\b",
        dotAll,
    )

    private fun Regex.fact(text: String): String? = find(text.trim())?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 3 }

    /** "remember that..." : the fact, or null. */
    fun rememberIntent(userText: String): String? = rememberA.fact(userText)

    /** "forget that..." / "delete ... from your memory" : what to forget, or null. */
    fun forgetIntent(userText: String): String? = forgetB.fact(userText) ?: forgetA.fact(userText)
}
