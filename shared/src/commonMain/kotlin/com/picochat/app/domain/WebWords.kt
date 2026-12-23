package com.picochat.app.domain

/** Word tools shared by the search: comparing words without case or accents, and leaving out the empty ones. */
internal object WebWords {
    private const val ACCENTS = "àâäáãåçéèêëíìîïñóòôöõúùûüýÿ’"
    private const val PLAIN = "aaaaaaceeeeiiiinooooouuuuyy'"

    /** Lower case without accents. Same length as [s], so positions stay valid. */
    fun fold(s: String): String = buildString(s.length) {
        for (c in s) {
            val low = c.lowercaseChar()
            val i = ACCENTS.indexOf(low)
            append(if (i < 0) low else PLAIN[i])
        }
    }

    private val word = Regex("[\\p{L}\\p{N}]+(?:[.,][0-9]+)*")

    /** Words that say nothing about the subject, in the four languages of the app. */
    private val empty: Set<String> = (
        // French
        "le la les un une des du de au aux et ou est sont ce cet cette ces il elle ils elles on je tu nous vous qui que quoi quel " +
            "quelle quels quelles qu en dans sur pour par avec sans se sa son ses ne pas plus moi toi me te ma mon mes ta ton tes a y " +
            "comment combien pourquoi quand etait fait faire peux peut dis dire donne donner alors mais si ca cela c d l s n j m t " +
            // English
            "the an of to in on at for by with and or is are was were be been do does did what which who whom whose when where why how " +
            "many much it its he she they his her their this that these those i you we my your me can could would tell give about from " +
            // Spanish
            "el los las una unos unas del al y o es son era que cual cuales quien cuando donde como cuanto cuanta cuantos por para con " +
            "sin su sus mi tu lo se hay " +
            // German
            "der die das den dem ein eine einen einem einer und oder ist sind war was wer wie wo wann warum welche welcher welches im am " +
            "zu von mit fur auf ich du er sie es wir ihr mein dein viel viele gibt"
        ).split(' ').toSet()

    /** Words of [s] that carry its meaning, as written, in order, once each. */
    fun keywords(s: String): List<String> = word.findAll(s).map { it.value }
        .filter { val f = fold(it); f !in empty && (f.length > 1 || f[0].isDigit()) }
        .distinctBy(::fold).toList()

    /** Forms to look for in a page: the start of a long word also finds its plural and its other endings. */
    fun stems(s: String): List<String> = keywords(s).map { w ->
        val f = fold(w)
        when {
            f.any(Char::isDigit) || f.length < 5 -> f
            f.length < 8 -> f.dropLast(1)
            else -> f.dropLast(2)
        }
    }.distinct()

    /** True when a word of the folded text [folded] starts with [stem], or is [stem] if [whole]. */
    fun has(folded: String, stem: String, whole: Boolean = false): Boolean {
        var at = folded.indexOf(stem)
        while (at >= 0) {
            val ends = !whole || folded.getOrNull(at + stem.length)?.isLetterOrDigit() != true
            if (ends && (at == 0 || !folded[at - 1].isLetterOrDigit())) return true
            at = folded.indexOf(stem, at + 1)
        }
        return false
    }
}
