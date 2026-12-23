package com.picochat.app.domain

/** Language of a message, among the four of the app. A small model does not find it alone when its instructions name another one. */
internal object TextLanguage {
    private val words = mapOf(
        "French" to (
            "le la les un une des du et est sont dans pour avec que qui je tu il elle nous vous mon ma mes ton ta ce cette quel quelle quels comment " +
                "pourquoi combien quand ou moi fais fait donne ecris explique peux sur pas ne plus au aux salut bonjour merci oui non stp idees c'est j'ai d'un d'une l'"
            ),
        "English" to (
            "the a an and is are in for with that this who i you he she we they my your what which how why when where me do does did give write explain " +
                "can could about not of to on hello hi thanks yes please it's i'm was were"
            ),
        "Spanish" to (
            "el los las un una unos y es son en para con que quien yo tu nosotros mi su este esta cual como por cuando donde dame escribe explica " +
                "puedes del al hola gracias si no soy tengo hay sobre"
            ),
        "German" to (
            "der die das ein eine einen und ist sind in fur mit dass wer ich du er sie wir mein meine dein dieser welche wie warum wann wo mir gib schreib " +
                "erklare kannst nicht zu auf hallo danke ja nein habe bin von uber im"
            ),
    ).mapValues { it.value.split(' ').toSet() }
    private val split = Regex("[^\\p{L}']+")
    private val elided = Regex("\\b[cdjlmnst]'|\\bqu'")

    /** English name of the language, or null when the message is too short or mixed to tell. */
    fun of(text: String): String? {
        val t = WebWords.fold(text.take(600))
        val said = t.split(split).filter { it.isNotEmpty() }
        val scores = words.mapValues { (name, list) -> said.count { it in list } + if (name == "French") elided.findAll(t).count() else 0 }
        val (best, second) = scores.entries.sortedByDescending { it.value }
        return best.key.takeIf { best.value > 0 && best.value > second.value }
    }
}
