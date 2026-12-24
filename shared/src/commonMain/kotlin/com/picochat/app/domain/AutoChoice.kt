package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage

/** What the app decides alone for each message, so that nobody has to find a setting first. */
internal object AutoChoice {
    private val reasoning = Regex(
        "\\bpourquoi\\b|\\bcompare|\\bcomparatif\\b|\\banalyse|\\bargument|\\bdemontre|\\bprouve|\\bresou[ds]|\\bprobleme\\b|\\bstrategie\\b|\\boptimise|\\bavantages? et\\b|" +
            "\\bpour et (?:le )?contre\\b|\\betape par etape\\b|\\ben detail\\b|\\bapprofondi|\\bdebug|\\bbug\\b|\\bequation|\\balgorithme|" +
            "\\bwhy\\b|\\banaly[sz]e|\\bprove\\b|\\bsolve\\b|\\bproblem\\b|\\bstrategy\\b|\\boptimi[sz]e|\\bpros and cons\\b|\\bstep by step\\b|\\bin depth\\b|\\balgorithm|" +
            "\\bpor que\\b|\\banaliza|\\bdemuestra|\\bresuelve|\\bproblema\\b|\\bpaso a paso\\b|\\bwarum\\b|\\bvergleich|\\banalysier|\\bbeweis|\\blose\\b|\\bschritt fur schritt\\b",
    )
    private val number = Regex("\\d+(?:[.,]\\d+)?")

    private val photo = Regex(
        "^(?:(?:tu )?(?:peux|pourrais)[ -]?(?:tu )?|can you |could you |puedes |kannst du )?(?:me |m')?(?:montre[rz]?|affiche[rz]?|donne[rz]?|fai[st] voir|je veux(?: voir)?|" +
            "show|give|display|muestra|ensena|zeig)?(?:[- ](?:moi|me|mir))?\\s*(?:une?|des|la|les|a|the|some|una|la|ein|eine)?\\s*" +
            "(?:vraies? |real )?(?:photos?|pictures?|images?|foto|imagen|bild) (?:de l'|de la |de |du |des |d'|of |von |vom )(.{2,60}?)" +
            "(?:[\\s,]*(?:stp|svp|s'il (?:te|vous) plait|please|por favor|bitte))?[\\s.!?]*$",
    )

    /** What the person wants to see a real photo of, or "". The app adds the photo: most models say that they cannot show one. */
    fun photo(question: String): String {
        val q = question.trim()
        val said = photo.find(WebWords.fold(q))?.groups?.get(1)?.value ?: return ""
        val at = WebWords.fold(q).lastIndexOf(said)
        return q.substring(at, at + said.length)
    }

    /** True when thinking before answering is worth the wait: several constraints, a reasoning, code to correct. */
    fun isHard(question: String, previous: List<ChatMessage>): Boolean {
        if (ChatTopic.kind(question, previous) != MessageKind.OTHER) return false
        val t = WebWords.fold(question)
        val signs = listOf(
            reasoning.containsMatchIn(t),
            number.findAll(t).count() >= 3,
            "```" in question,
            question.length > 350,
            question.count { it == '?' } >= 2,
            question.lines().count { it.trimStart().startsWith("-") || it.trimStart().firstOrNull()?.isDigit() == true } >= 3,
        ).count { it }
        return signs >= 2 || (reasoning.containsMatchIn(t) && WebWords.keywords(question).size >= 6)
    }
}
