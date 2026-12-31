package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole

/**
 * Messages that ask for a picture or a sound. The app does these itself: a model writes about a photo it cannot show,
 * or invents what is on it. Every pattern reads the text without accents ([WebWords.fold], same length as the original).
 */
internal object MediaRequests {
    private const val ASK = "(?:(?:est[- ]ce que )?(?:tu )?(?:peux|pourrais)[- ]?(?:tu )?|can you |could you |puedes |kannst du )?(?:me |m')?"
    private const val END = "(?:[\\s,]*(?:stp|svp|s'il (?:te|vous) plait|please|por favor|bitte))?[\\s.!?]*$"
    private const val PICTURE = "(?:photos?|pictures?|images?|foto|imagen|bild|visage|tete|face)"

    // ---- A real photo

    private val possessive = Regex(
        "^$ASK(?:montre[rz]?|affiche[rz]?|fai[st] voir|je veux voir|show|muestra|zeig)(?:[- ](?:moi|me|mir))?\\s*(?:sa|son|his|her|their|its)\\s+$PICTURE$END" +
            "|^(?:a quoi (?:il|elle) ressemble|a quoi ressemble[- ]t[- ](?:il|elle)|what does (?:he|she|it) look like)$END",
    )
    private val bare = Regex(
        "^$ASK(?:montre[rz]?|affiche[rz]?|donne[rz]?|fai[st] voir|je veux(?: voir)?|show|give)(?:[- ](?:moi|me))?\\s*(?:une?|la|a|the)\\s+(?:vraie |real )?(?:photo|image|picture)$END",
    )
    private val pronoun = Regex(
        "^(?:lui|elle|eux|elles|ca|cela|ce dernier|cette derniere|him|her|them|it|this|that|el|ella|ihm|ihr|" +
            "(?:cette|cet|ce) (?:personne|homme|femme|monument|animal|ville|pays|lieu|endroit|chose|objet|plante)|(?:this|that) (?:person|man|woman|place|animal|thing|monument|city|country|plant|object))$",
    )
    private val own = Regex("^(?:moi|toi|mon|ma|mes|ton|ta|tes|notre|nos|votre|vos|my|me|your|our)\\b")
    private val andMore = Regex("\\b(?:et|puis|and|then) (?:raconte|dis|explique|parle|donne|decris|tell|say|explain|describe|give)\\b")

    /** Words that name what a real photo is asked of: "" for "him", "this monument"... and null when no photo is asked. */
    fun photo(question: String): String? {
        val t = WebWords.fold(question.trim())
        if (possessive.containsMatchIn(t) || bare.containsMatchIn(t)) return ""
        val said = AutoChoice.photo(question).ifEmpty { return null }
        val folded = WebWords.fold(said)
        return when {
            own.containsMatchIn(folded) || andMore.containsMatchIn(folded) -> null
            pronoun.matches(folded) -> ""
            else -> said
        }
    }

    // ---- Who "him" is

    private val name = Regex("\\p{Lu}[\\p{L}'’\\-]+(?:\\s+(?:(?:de|du|van|von|da|di)\\s+)?\\p{Lu}[\\p{L}'’\\-]+)+")
    private val single = Regex("(?<=[\\p{Ll},] )\\p{Lu}\\p{Ll}[\\p{L}'’\\-]+")
    private val bold = Regex("\\*\\*(\\p{Lu}[^*\\n]{1,50})\\*\\*")
    private val starters = setOf(
        "le", "la", "les", "un", "une", "il", "elle", "ce", "cette", "voici", "oui", "non", "bonjour", "merci", "selon", "en", "au", "qui", "quel", "quelle",
        "the", "a", "an", "he", "she", "it", "this", "here", "yes", "no", "hello", "who", "what", "montre", "montre-moi", "donne", "parle", "dis",
    )

    private fun names(text: String, pattern: Regex): String? = pattern.findAll(text).map { m ->
        val words = (m.groups.getOrNull(1)?.value ?: m.value).split(' ').dropWhile { it.lowercase() in starters }
        words.joinToString(" ").trim(' ', ':', '.', ',')
    }.firstOrNull { it.length > 2 }

    private fun MatchGroupCollection.getOrNull(i: Int) = if (i < size) get(i) else null

    /** What "him" or "it" means after [before], or null when the conversation does not tell. */
    fun subjectOf(before: List<ChatMessage>): String? {
        val asked = before.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
        val answered = Citations.remove(withoutThoughts(before.lastOrNull { it.role == ChatRole.ASSISTANT }?.text.orEmpty()))
        return names(asked, name) ?: names(answered, bold) ?: names(answered, name) ?: names(answered, single)
            ?: names(asked, single) ?: ChatTopic.subject(before).takeIf { it.isNotBlank() && it.length <= 60 }
    }

    // ---- A new picture

    private const val MAKE = "(?:dessine[rz]?|genere[rz]?|cree[rz]?|fai[st]|fabrique[rz]?|produis|draw|generate|create|make|paint|dibuja|genera|crea|haz|zeichne|erstelle|male)"
    private val drawing = Regex(
        "^$ASK$MAKE(?:[- ](?:moi|me|mir))?\\s+(?:une? |des |a |an |some |una |un |ein |eine )?(?:(?:nouvelle |autre |new |another )?" +
            "(?:image|photo|dessin|illustration|picture|logo|affiche|poster|avatar|fond d'ecran|wallpaper|icone|icon|imagen|dibujo|bild|zeichnung))\\b" +
            "|^$ASK(?:dessine[rz]?|draw|dibuja|zeichne)(?:[- ](?:moi|me|mir))?\\s+\\S.{2,}",
    )
    /** Written by the model as text or code, not painted. */
    private val written = Regex("\\b(?:svg|ascii|code|mermaid|html|css|diagramme|diagram|schema|graphique|chart|graphe|3d|stl|tableau|python|latex)\\b")

    fun drawing(question: String): Boolean = WebWords.fold(question.trim()).let { drawing.containsMatchIn(it) && !written.containsMatchIn(it) }

    // ---- Sounds

    private val music = Regex(
        "^$ASK(?:genere[rz]?|cree[rz]?|compose[rz]?|fai[st]|joue[rz]?|generate|create|make|compose|play)(?:[- ](?:moi|me))?\\s+" +
            "(?:(?:une?|a|an|some|de la|du|le) )?(?:petit[e]? |courte? |short )?(?:musique|melodie|instrumental|morceau de musique|bruitage|effet sonore|bruit d|son d[e']|music|melody|sound effect|sound of|beat\\b)",
    )
    private val aboutText = Regex("\\b(?:paroles|lyrics|texte|code|script|partition|accords|chords|liste|playlist|python)\\b")

    /** Music or a sound effect, which no part of the app can make. */
    fun music(question: String): Boolean = WebWords.fold(question.trim()).let { music.containsMatchIn(it) && !aboutText.containsMatchIn(it) }

    private val audioFile = Regex(
        "^$ASK(?:genere[rz]?|cree[rz]?|fai[st]|enregistre[rz]?|convertis|transforme[rz]?|mets|lis|donne|make|create|generate|record|convert|turn|read)\\b.{0,80}?" +
            "\\b(?:fichier audio|fichier son|version audio|audio file|audio version|mp3|wav|(?:un|an?) audio)\\b" +
            "|\\b(?:en|in|as) (?:un |an? )?(?:fichier )?(?:audio|mp3|wav)\\b",
    )
    private val notAudio = Regex("\\b(?:comment|how|code|script|lecteur|player|python|convertisseur|converter|logiciel)\\b")

    /** The answer is wanted as a sound file. */
    fun audio(question: String): Boolean = WebWords.fold(question.trim()).let { audioFile.containsMatchIn(it) && !notAudio.containsMatchIn(it) }

    private val previous = Regex(
        "\\b(?:ca|cela|ta (?:derniere )?reponse|la reponse|ce (?:texte|message)|ton (?:texte|message)|that|this|your (?:last )?answer)\\b|\\b(?:lis|mets|convertis|transforme)[- ](?:le|la)\\b|\\b(?:read|turn|convert) it\\b",
    )

    /** "Read that as an audio file": the sound is of the last answer, nothing new is written. */
    fun audioOfLast(question: String): Boolean = audio(question) && question.length < 90 && previous.containsMatchIn(WebWords.fold(question))
}
