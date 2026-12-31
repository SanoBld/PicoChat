package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole

/** What a message does in the conversation, when it says nothing alone. */
internal enum class MessageKind {
    /** "vérifie", "t'es sûr ?": the last answer must be compared with the web. */
    CHECK,

    /** "non, pour Fortnite": the last request again, with something changed. */
    CORRECTION,

    /** "plus court", "un vrai tableau": the last answer written in another way. */
    REWORK,

    /** "b", "?": nothing to understand. */
    UNCLEAR,
    OTHER,
}

/**
 * Understands a message with the ones before it: "vérifie" is about the last subject, not about the verb.
 * No AI is used: small models are bad at it. Every pattern reads text without accents ([WebWords.fold]).
 */
internal object ChatTopic {
    private const val POLITE = "(?:stp|svp|s'il (?:te|vous) plait|please|por favor|bitte|merci|pico)"
    private const val START = "^(?:(?:non|nan|nn|no|nein|mais|ok|et|and|but|y|und|alors|bah?|euh|$POLITE)[\\s,.!]+)*"
    private const val END = "(?:[\\s,]*$POLITE)?[\\s.!?]*$"
    private const val DETAILS =
        "(?:[\\s-]+(?:moi|les?|la|l'|tes|tous|toutes?|tout|ca|cela|cette|ces|ce|que c'est|vrai(?:ment)?|bien|encore|mieux|" +
            "sur|dans|en|web|internet|ligne|google|the|your|this|that|it|all|again|on|online|esto|eso|la|los|tu|die|das|deine|es|nochmal|" +
            "infos?|informations?|donnees|reponses?|faits|dates?|chiffres?|sources?|facts?|answers?|numbers?|informacion|datos|respuesta|antwort|fakten))*"

    private val check = Regex(
        "$START(?:(?:tu )?(?:peux|pourrais)[ -]?(?:tu )?|can you |could you |puedes |kannst du )?(?:re)?" +
            "(?:verifi(?:e|er|es|ez|ca|car)|controle[rsz]?|confirm(?:e|er|es|ez|a)?|(?:double[- ]?)?check|verify|(?:uber)?pruf(?:e|en)?|comprueba)$DETAILS$END|" +
            "$START(?:(?:tu )?es|t'es|vous etes|est-ce que tu es) (?:vraiment |bien )?surs?(?: de (?:toi|ca|tes \\w+|ta reponse))?$END|" +
            "$START(?:are you (?:really )?sure|is (?:that|this|it) (?:true|right|correct)|estas segur[oa]|es (?:cierto|verdad)|bist du (?:dir )?sicher|stimmt das)$END|" +
            "$START(?:c'est (?:vraiment )?(?:vrai|faux|sur|juste|exact|bon|pas (?:vrai|bon|ca|juste))(?: ca)?|(?:that's|this is) (?:wrong|false|not true)|das ist falsch|es falso)$END|" +
            "$START(?:(?:tes|quelles|donne(?:[- ]moi)? (?:tes|les)|your|what are your) )?sources?$END",
    )
    /** "pas du tout", "tu inventes": the last answer is wrong. After a question of the assistant, "pas du tout" only answers it. */
    private val denial = Regex(
        "$START(?:(?:absolument |vraiment )?pas du tout|du tout|pas vrai(?:ment)?|faux|archi ?faux|(?:c'est )?(?:n'importe quoi|du grand n'importe quoi|pas (?:exact|correct|possible|du tout (?:ca|vrai|exact)))|" +
            "(?:mais )?(?:tu|vous) (?:te |t'es |vous |etes )?(?:tromp\\w+|as tort|avez tort|invent\\w+|men[st]\\w*|hallucin\\w+|dis n'importe quoi|racontes? n'importe quoi)|t'as tort|" +
            "not at all|wrong|nonsense|(?:you are|you're) (?:wrong|mistaken|lying|making (?:it|this|that) up)|you made (?:it|this|that) up|that's not (?:right|correct|it)|" +
            "para nada|te equivocas|mentira|(?:te lo )?inventas|(?:uber|ganz und )?(?:haupt nicht|gar nicht)|du (?:irrst dich|erfindest das|lugst)|falsch|unsinn)$DETAILS$END",
    )

    /** "nan mais les infos données": still about the facts of the last answer. */
    private val facts = Regex(
        "$START(?:je (?:parle|parlais) (?:de |des )?)?(?:les|tes|ces|des|the|your|these|las|tus|die|deine) (?:infos?|informations?|dates?|chiffres?|reponses?|donnees|faits|facts|answers?|numbers|datos|informacion|fakten|daten)" +
            "(?: (?:que )?(?:tu |t'as |you |have |m'as |m'a |as )*(?:donnee?s?|dites?|dis|gave|given|gegeben|dado|dada))?" +
            "(?: (?:sont|est|are|is|son|sind) (?:toutes? |tous |pas |not |all |no |nicht )*(?:fausses?|faux|bonn?e?s?|vraie?s?|exacte?s?|correctes?|justes?|wrong|false|right|true|falsas?|correctos?|falsch|richtig)| fausses?)?$END",
    )
    private val correction = Regex(
        "^(?:(?:mais )?(?:(?:non|nan|nn|nope|pas ca|not that)[\\s,.!]+|(?:no|nein)(?:[,.!]+\\s*|\\s+(?=(?:for|about|i mean|i meant|para|sobre|digo|fur|uber|ich meine)\\b)))(?:(?:mais|je (?:parle|parlais|voulais dire|veux dire)|i (?:mean|meant)|ich meine|digo)\\s+)?" +
            "(?:(?:pour|sur|de|du|des|d'|a propos de|for|about|on|para|sobre|de|fur|uber)\\s+)?" +
            "|(?:je (?:parle|parlais|voulais dire)|i (?:mean|meant)|ich meine)\\s+(?:(?:de|du|des|d'|about|sur)\\s*)?)(?=\\S)",
    )
    private val rework = Regex(
        "$START(?:c'est )?(?:(?:un peu |beaucoup |bien |much |a bit |mucho |viel )?(?:plus|moins|more|less|trop|too|mas|menos|demasiado) (?:de )?" +
            "(?:court|long|simple|detaille|detail|detailed|short|precis|clair|drole|serieux|corto|largo|details?)\\w*|shorter|longer|simpler|kurzer|langer|einfacher|" +
            "(?:refais|recommence|reessaye?|encore|continue[rz]?|la suite|developpe[rz]?|resume[rz]?|explique[rz]?(?: mieux)?|reformule[rz]?|corrige[rz]?|" +
            "redo|try again|again|go on|explain|sigue|otra vez|weiter|nochmal)(?:[- ](?:moi|le|la|les|ca|it|that|tout|un autre|une autre))*|" +
            "(?:un|une|a) (?:autre|another)|another one|en (?:tableau|liste)|(?:surligne[rz]?|mets? en (?:evidence|valeur)|highlight|resalta|markiere|hebe)(?: [\\p{L}']+){0,6}(?: hervor)?|" +
            "(?:en|in|auf) (?:anglais|francais|espagnol|allemand|english|french|spanish|german|ingles|frances|espanol|aleman|englisch|deutsch))$END",
    )

    /** Short answers to a question of the assistant. Three letters that are none of them are a slip of the finger. */
    private val shortWords = setOf(
        "oui", "non", "ok", "nan", "yes", "no", "si", "ja", "hey", "hi", "yo", "lol", "mdr", "stp", "svp", "go", "bye", "cv", "slt", "bjr", "cc", "wow", "top", "sup",
        "ha", "ah", "oh", "bof", "un", "one", "uno",
    )
    private val signsOnly = Regex("^[^\\p{L}\\p{N}]*$")

    /** Words that say how to answer, not what about. */
    val format = (
        "tableau tableaux liste listes fichier fichiers resume resumes texte textes vrai vraie vrais tous toutes tout toute complet complete truc trucs chose choses " +
            "ecris ecrit ecrire redige rediger cree creer genere generer faites fais montre montrer affiche explique expliquer parle parler veux voudrais aimerais " +
            "poeme poemes histoire histoires chanson conte mail lettre poem story song letter cuento cancion carta gedicht geschichte lied brief " +
            "surligne surligner surligné important importants importante importantes highlight resalta markiere " +
            "besoin merci stp svp info infos information informations meilleur meilleure meilleurs mieux autre autres encore juste bien " +
            "table tables list lists file files summary text real all complete thing things write make create generate show explain talk want need better another again just " +
            "tabla tablas lista listas archivo resumen texto todos todas escribe haz muestra explica quiero mejor otro otra " +
            "tabelle liste datei zusammenfassung alle schreib mach zeig erklar will besser andere"
        ).split(' ').toSet()

    fun kind(text: String, previous: List<ChatMessage>): MessageKind {
        val t = WebWords.fold(text).trim()
        // After an error or a stop there is no answer to talk about.
        val before = previous.lastOrNull()?.takeIf { it.role == ChatRole.ASSISTANT && it.text.isNotBlank() }
        return when {
            signsOnly.matches(t) -> MessageKind.UNCLEAR
            before == null || WebIntent.smallTalk.matches(t) -> MessageKind.OTHER
            check.containsMatchIn(t) || (facts.containsMatchIn(t) && t.length <= 80) -> MessageKind.CHECK
            denial.containsMatchIn(t) -> if (before.text.trimEnd().endsWith('?')) MessageKind.OTHER else MessageKind.CHECK
            t.length <= 80 && correction.find(t)?.value?.isNotEmpty() == true && words(corrected(text)).isNotEmpty() -> MessageKind.CORRECTION
            t.length <= 60 && (rework.containsMatchIn(t) || (words(text).isEmpty() && WebWords.keywords(text).isNotEmpty() && !WeakAnswer.asksText(text))) -> MessageKind.REWORK
            // "b" can be the answer to a quiz.
            isSlip(t) && '?' !in before.text -> MessageKind.UNCLEAR
            else -> MessageKind.OTHER
        }
    }

    private fun isSlip(t: String): Boolean {
        val w = t.trim { !it.isLetterOrDigit() }
        if (w.isEmpty() || w.any { !it.isLetter() } || w in shortWords) return false
        return w.length <= 2 || (w.length <= 5 && w.none { it in "aeiouy" })
    }

    /** [text] without "non, pour": what the correction asks. */
    fun corrected(text: String): String = correction.find(WebWords.fold(text.trim()))?.let { text.trim().substring(it.range.last + 1).trim() } ?: text

    /** Words of [text] about its subject. */
    fun words(text: String): List<String> = WebWords.keywords(WebIntent.bare(text)).filter { w ->
        val f = WebWords.fold(w)
        f !in format && (f.length < 7 || format.none { near(f, it) })
    }

    /** What the last messages were about, in a few words. "" when nothing says it. */
    fun subject(previous: List<ChatMessage>): String {
        var found = emptyList<String>()
        for (i in previous.indices.reversed()) {
            val m = previous[i]
            if (m.role != ChatRole.USER) continue
            val before = previous.subList(0, i)
            val kind = kind(m.text, before)
            if (kind == MessageKind.CHECK || kind == MessageKind.REWORK || kind == MessageKind.UNCLEAR) continue
            val said = found.map(WebWords::fold)
            val own = words(if (kind == MessageKind.CORRECTION) corrected(m.text) else m.text).filter { WebWords.fold(it) !in said }
            found = own + found
            if (found.isNotEmpty() && kind == MessageKind.OTHER && !WebIntent.isFollowUp(WebWords.fold(m.text).trim())) break
        }
        // "fais une recette": only the answer says which one.
        val name = if (found.size < 2) title(previous.lastOrNull { it.role == ChatRole.ASSISTANT }?.text.orEmpty()) else ""
        return spelled((found.take(8) + words(name).filter { w -> found.none { WebWords.fold(it) == WebWords.fold(w) } }).joinToString(" "), previous)
    }

    private val titled = Regex("(?m)^#{1,3}\\s+(.{3,60})$|\\*\\*([^*\\n]{3,60})\\*\\*")

    /** What an answer is about: its first title or bold words, or its first line ("Voici une recette de crêpes :"). */
    private fun title(answer: String): String {
        val name = titled.findAll(answer).map { (it.groupValues[1] + it.groupValues[2]).trim() }.firstOrNull { !it.endsWith(':') && '?' !in it }
        val first = answer.trim().substringBefore('\n').trim()
        return name ?: first.takeIf { it.endsWith(':') && it.length < 100 }?.replace("*", "").orEmpty()
    }

    /** The last answer only asked something back: there is nothing in it to check. */
    fun onlyAsked(previous: List<ChatMessage>): Boolean {
        val answer = previous.lastOrNull { it.role == ChatRole.ASSISTANT }?.text.orEmpty().trim()
        return answer.endsWith('?') && answer.length < 300
    }

    /** Corrects the words of [query] with the ones the assistant wrote several times: "forntite" becomes "Fortnite". */
    fun spelled(query: String, previous: List<ChatMessage>): String {
        val known = previous.filter { it.role == ChatRole.ASSISTANT }.takeLast(4).flatMap { m -> word.findAll(m.text.take(6000)).map { it.value } }
            .filter { it.length >= 5 }.groupingBy(WebWords::fold).eachCount()
        if (known.isEmpty()) return query
        val written = previous.filter { it.role == ChatRole.ASSISTANT }.takeLast(4).joinToString(" ") { it.text.take(6000) }
        return word.replace(query) { m ->
            val w = WebWords.fold(m.value)
            if (w.length < 5 || w in known) return@replace m.value
            val best = known.entries.filter { it.value >= 2 && it.key[0] == w[0] && near(w, it.key) }.maxByOrNull { it.value }
            // Plural or another ending: not a mistake.
            if (best == null || best.key.startsWith(w) || w.startsWith(best.key)) {
                m.value
            } else {
                word.findAll(written).first { WebWords.fold(it.value) == best.key }.value
            }
        }
    }

    private val word = Regex("\\p{L}+")

    private fun near(a: String, b: String): Boolean =
        distance(a, b) <= (if (a.length < 8) 1 else 2) || (a.length == b.length && a.toList().sorted() == b.toList().sorted())

    /** Letters to change, add, remove or swap to go from [a] to [b]. */
    private fun distance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 2) return 9
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
