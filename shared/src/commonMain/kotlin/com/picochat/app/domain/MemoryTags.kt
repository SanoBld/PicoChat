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
    private val otherTags = Regex("\\[\\[(?:map-(?:point|route|clear)|search:|image:|imagine:|calc:)[^\\]]*\\]\\]", RegexOption.IGNORE_CASE)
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
    fun harvest(answer: String, userText: String, hadFiles: Boolean, save: (String) -> Boolean = MemoryStore::add): List<String> {
        val events = mutableListOf<String>()
        val found = old.findAll(answer).map { "memory" to it.groupValues[1] } +
            tag.findAll(answer).map { it.groupValues[1].lowercase() to it.groupValues[2] }
        for ((kind, body) in found) {
            val f = body.trim()
            if (f.isEmpty() || f == "..." || '<' in f || f.contains("short fact", ignoreCase = true)) continue
            when (kind) {
                "memory" -> {
                    val fromTask = hadFiles && fileLike.containsMatchIn(f)
                    if (f.length <= 160 && !fromTask && !passing.containsMatchIn(f) && grounded(f, userText) && save(f)) events += "+ $f"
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

    /** True only today: "tired today" kept as a memory comes back in every later chat. */
    internal val passing = Regex(
        "\\b(?:aujourd'hui|ce (?:soir|matin|midi)|cet apr[èe]s-midi|en ce moment|today|tonight|this (?:morning|afternoon|evening)|right now|hoy|esta (?:noche|ma[ñn]ana)|heute|gerade)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val fileLike = Regex(
        "\\.(pdf|docx?|xlsx?|pptx?|txt|csv|png|jpe?g|zip)\\b|\\b(pdf|fichier|file|document)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val askedToForget = Regex("oubli|forget|vergiss|olvida|supprim|efface|enl[eè]ve|retire|delete|remove|l[öo]sch", RegexOption.IGNORE_CASE)

    // ---- Typed by the person: done by the app itself (small models are unreliable)

    private const val POLITE = "(?:please\\s+|stp\\s+|s'il te pla[iî]t\\s+)?"
    private val rememberA = Regex(
        "^\\s*$POLITE(?:retiens|rappelle[- ]toi|souviens[- ]toi|m[ée]morise|remember|memorize|merk dir|recuerda)\\b[\\s,:]*" +
            "(?:que|that|dass|qu'|:)?\\s*(.+)$",
        dotAll,
    )

    /** These verbs have other uses ("save this as a PDF", "note ce texte sur 20"): they need "that" or a colon. */
    private val rememberB = Regex(
        "^\\s*$POLITE(?:enregistre|note|save|speichere|guarda)\\b(?:\\s+(?:que|that|dass)\\b|\\s+qu'|\\s*:)\\s*(.+)$",
        dotAll,
    )
    private val forgetA = Regex("^\\s*(?:oublie|oubliez|forget|vergiss|olvida)\\b[\\s,:]*(?:que|that|dass|qu'|:)?\\s*(.+)$", dotAll)
    private val forgetB = Regex(
        "^\\s*(?:supprime|efface|retire|enl[eè]ve|delete|remove|l[öo]sche)\\s+(.+?)\\s+(?:de|from|aus|din)\\s+" +
            "(?:ta|ma|la|your|the|deiner|der)\\s+(?:m[ée]moire|memory|ged[äa]chtnis)\\b",
        dotAll,
    )

    private fun Regex.fact(text: String): String? = find(text.trim())?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 3 }

    /** "retiens-le": nothing that can be saved. */
    private val onlyPronoun = Regex("^-?(?:le|la|les|[çc]a|cela|it|this|that|them|lo|es|das|bien)[\\s.!]*$", RegexOption.IGNORE_CASE)

    /** "remember that..." : the fact, or null. */
    fun rememberIntent(userText: String): String? =
        if (userText.trimEnd().endsWith('?')) null else (rememberA.fact(userText) ?: rememberB.fact(userText))?.takeIf { it.length <= 300 && !onlyPronoun.matches(it) }

    /** "forget that..." / "delete ... from your memory" : what to forget, or null. */
    fun forgetIntent(userText: String): String? = forgetB.fact(userText) ?: forgetA.fact(userText)

    // ---- Said in passing ("I live in Lyon"): found by the app when the model is too small to use the tags well

    private val personal = Regex(
        "(?:^|[.!;,\\n]\\s*|\\b(?:et|and|y|und)\\s+)(" +
            "(?:je m'appelle|mon (?:pr[ée]nom|nom) est|my name is|me llamo|mi nombre es|ich hei(?:ß|ss)e|mein name ist)\\s+\\p{L}[\\p{L}' -]{1,40}|" +
            "(?:j'habite|je vis|i live|vivo|ich wohne|ich lebe)\\s+(?:actuellement |currently )?(?:à|a|en|au|aux|dans|in|at|near|près de|cerca de)\\s+\\p{L}[\\p{L}' -]{1,40}|" +
            "j'ai\\s+\\d{1,3}\\s+ans|i(?:'m| am)\\s+\\d{1,3}(?:\\s+years old)?|tengo\\s+\\d{1,3}\\s+años|ich bin\\s+\\d{1,3}(?:\\s+jahre alt)?|" +
            "(?:je suis|i(?:'m| am)|soy|ich bin)\\s+(?:allergique|v[ée]g[ée]tarien(?:ne)?|v[ée]gan|allergic|vegetarian|vegan|al[ée]rgic[oa]|vegetarian[oa]|allergisch|vegetarier(?:in)?)" +
            "[^.!?;,\\n]{0,60}|" +
            "(?:je travaille|i work|trabajo|ich arbeite)\\s+(?:comme|dans|chez|à|as|in|at|for|como|en|als|bei)\\s+[^.!?;,\\n]{2,60})" +
            "\\s*(?=$|[.!;,\\n]|(?:et|and|y|und)\\s)",
        RegexOption.IGNORE_CASE,
    )

    /** The sentence is a text to work on, not something about the person. */
    private val aboutText = Regex(
        "\\b(?:tradui|translat|traduc|[üu]bersetz|corrig|korrig|r[ée][ée]cri|reformul|rewrite|rephrase|r[ée]sum|summar|invente|imagine|histoire|story|po[èe]me?|" +
            "personnage|character|dialogue|exemple|example)",
        RegexOption.IGNORE_CASE,
    )
    private val joined = Regex("\\s+(?:et|and|y|und)\\s+.*$", RegexOption.IGNORE_CASE)

    /** Lasting facts the person states about themselves, in their own words. */
    fun personalFacts(userText: String): List<String> {
        if (userText.length > 400 || '?' in userText || '"' in userText || '«' in userText || aboutText.containsMatchIn(userText)) return emptyList()
        // Cut at "and", so that the next fact is read on its own.
        val parts = userText.split(Regex("(?<=[^\\s])\\s+(?=(?:et|and|y|und)\\s+(?:je|j'|i|i'm|my|mon|vivo|tengo|soy|trabajo|ich)\\b)", RegexOption.IGNORE_CASE))
        return parts.flatMap { p -> personal.findAll(p).map { it.groupValues[1] } }
            .map { it.replace(joined, "").trim().replaceFirstChar(Char::uppercase) }.distinct().take(4)
    }
}
