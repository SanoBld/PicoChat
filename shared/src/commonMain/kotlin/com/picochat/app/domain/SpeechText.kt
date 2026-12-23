package com.picochat.app.domain

private val thinkBlock = Regex("""<think>[\s\S]*?</think>""")
private val hiddenTag = Regex("""\[\[[\s\S]*?]]""")
private val codeBlock = Regex("""```[\s\S]*?```""")

/** What can be said of an answer that is being written: no reasoning, no code, no [[tags]], not even half-written ones. */
internal fun speakable(raw: String): String =
    raw.replace(thinkBlock, "").substringBefore("<think>").replace(codeBlock, " ").substringBefore("```").replace(hiddenTag, "").let { s ->
        val open = s.lastIndexOf("[[")
        if (open >= 0) s.substring(0, open) else s
    }

private val abbreviations = setOf("mr", "mrs", "ms", "dr", "st", "mme", "sr", "sra", "bzw", "vs", "ex", "env", "ca", "nr")

/** The full stop at [at] does not end a sentence: "M. Dupont", "Dr. House", or the "1." of a list. */
private fun isAbbreviation(s: String, at: Int): Boolean {
    var from = at
    while (from > 0 && s[from - 1].isLetterOrDigit()) from--
    val word = s.substring(from, at)
    if (word.isEmpty()) return false
    if (word.all { it.isDigit() }) return s.substring(0, from).substringAfterLast('\n').isBlank()
    return word.length == 1 && word[0].isUpperCase() || word.lowercase() in abbreviations
}

/** Characters after which a comma is a good enough place to start speaking, and to breathe in an endless sentence. */
private const val FIRST_CLAUSE = 24
private const val LONG_SENTENCE = 160

/**
 * The next piece of [rest] to say, or null while the sentence is not finished. [first]: nothing was said yet, a part of
 * the sentence is enough to start.
 */
internal fun nextSentence(rest: String, finished: Boolean, first: Boolean = false): String? {
    for (i in 0 until rest.length - 1) {
        val c = rest[i]
        val end = when (c) {
            '\n' -> true
            '.' -> rest[i + 1].isWhitespace() && !isAbbreviation(rest, i)
            '!', '?', '…', ':' -> rest[i + 1].isWhitespace()
            ',', ';' -> rest[i + 1].isWhitespace() && i >= if (first) FIRST_CLAUSE else LONG_SENTENCE
            else -> false
        }
        // The typography of French puts a space before these marks: "Prêt ?" stays whole, and nothing blank is said.
        if (end && rest.substring(0, i).any { it.isLetterOrDigit() }) return rest.substring(0, i + 1)
    }
    return rest.takeIf { finished && it.isNotBlank() }
}

/** Decides when the person has finished speaking. */
object TurnEnd {
    private val unfinished = (
        "et ou mais donc car de du des le la les un une à au aux pour avec sans dans sur que qui quand si parce est euh heu alors mon ma mes " +
            "and or but so the a an of to in on for with without that which because is my um uh er " +
            "y o pero el los las una uno del al para con sin en porque es mi eh " +
            "und oder aber der die das ein eine einen zu mit ohne für von im dass weil ist mein äh ähm"
        ).split(' ').toSet()

    /** Silence to wait after [text], in ms: short after a full sentence, longer when the person looks for their words. */
    fun wait(text: String): Long {
        val t = text.trim()
        val last = t.trimEnd { !it.isLetterOrDigit() }.takeLastWhile { it.isLetterOrDigit() || it == '\'' || it == '’' }.lowercase()
        return when {
            last in unfinished || t.endsWith(",") || t.endsWith("…") || t.endsWith("...") || t.endsWith("-") -> 1800
            t.endsWith("?") || t.endsWith("!") -> 650
            t.endsWith(".") -> 800
            else -> 1000
        }
    }
}

/** Cleans what the speech recognition heard. */
internal object SpeechFilter {
    private val noise = Regex("""\[[^\]]*]|\([^)]*\)|\*[^*]*\*|[♪♫]+""")

    /** Canary writes "Donne - moi" and "bien ." */
    private val split = Regex("""(?<=\p{L}) - (?=\p{L})|\s+[.,](?=\s|$)""")

    /** Whisper learnt from subtitles: on a noise it writes the credits of a film. */
    private val credits = Regex(
        """sous-titr|amara\.org|soustitreur|merci d'avoir regard|thanks? (?:you )?for watching|subtitles? by|subtítulos|gracias por ver|untertitel|vielen dank fürs zuschauen""",
        RegexOption.IGNORE_CASE,
    )

    fun clean(phrase: String): String {
        val text = phrase.replace(noise, " ").replace(split) { it.value.trim() }.replace(Regex("\\s+"), " ").trim()
        if (text.none { it.isLetterOrDigit() } || (text.length < 90 && credits.containsMatchIn(text))) return ""
        return once(text)
    }

    /** Whisper sometimes writes the same sentence again and again until its room is full: said once is enough. */
    private fun once(text: String): String {
        val parts = text.split(' ')
        val plain = parts.map { it.lowercase().trim { c -> !c.isLetterOrDigit() } }
        for (size in 1..parts.size / 2) {
            // "non non" or "très très bien" are real words
            if (parts.size < size * 2 || (size < 3 && parts.size < size * 4)) continue
            if ((size until parts.size).all { plain[it] == plain[it - size] }) return parts.take(size).joinToString(" ")
        }
        return text
    }

    private fun words(s: String) = WebWords.fold(s).split(Regex("[^\\p{L}\\d]+")).filter { it.isNotEmpty() }

    /** True when [phrase] is the voice of the app coming back through the microphone: most of its words are in [spoken]. */
    fun isEcho(phrase: String, spoken: String): Boolean {
        val heard = words(phrase)
        val said = words(spoken).toSet()
        return heard.isEmpty() || heard.count { it in said } >= heard.size * 0.6
    }
}

/** Words that end a voice conversation, said alone. */
internal object VoiceCommands {
    private val goodbye = setOf(
        "au revoir", "a plus", "a plus tard", "bye", "stop", "arrete", "arrete toi", "c est tout", "c est bon merci", "merci c est tout", "merci au revoir",
        "ferme", "raccroche", "termine", "goodbye", "good bye", "bye bye", "see you", "that s all", "that s all thanks", "thanks that s all", "hang up", "stop listening",
        "adios", "hasta luego", "eso es todo", "gracias eso es todo", "para", "cuelga",
        "tschuss", "auf wiedersehen", "das ist alles", "danke das ist alles", "das war s", "auflegen", "stopp",
    )

    fun isGoodbye(text: String): Boolean {
        val said = WebWords.fold(text).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() && it != "pico" }.joinToString(" ")
        return said in goodbye
    }
}
