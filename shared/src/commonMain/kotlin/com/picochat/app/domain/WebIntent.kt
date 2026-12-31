package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.Prefs
import com.picochat.app.util.localDateTimeString

/**
 * Decides when a message needs the web, and turns it into a good search query.
 * No AI is used here: small models are bad at both. Every pattern reads text without accents ([WebWords.fold]).
 */
object WebIntent {
    private val code = Regex("```[\\s\\S]*?(?:```|$)")

    /** "regarde sur internet", even mistyped: "regarde son internet". It says where to look, not what for. */
    private const val ORDER =
        "\\b(?:va |vas |peux[- ]tu |tu peux )?(?:regarde[rz]?|cherche[rz]?|recherche[rz]?|verifie[rz]?|renseigne[- ]toi|voir|look|check|search|busca|mira|such|suche|schau)(?: (?:bien|ca|le|la|les|it|that|donc|un peu|toi))*" +
            " (?:s[a-z]{1,3}|dans|avec|on|en|im|the)? ?(?:the |le |l'|la )?(?:web|internet|google|net)\\b"
    private val order = Regex("[\\s,.]*(?:et |and |y |und )?$ORDER[\\s.!]*$")

    /** "search the web for ...": the person asks for it. */
    private val asked = Regex(
        ORDER + "|\\b(?:sur|dans) (?:le |l')?(?:web|internet|google|net)\\b|\\bsur google\\b|\\b(?:cherche|recherche|verifie|regarde) en ligne\\b|" +
            "\\brenseigne[- ]toi\\b|^(?:fais (?:moi )?une recherche|recherche|cherche)\\b|" +
            "\\b(?:search|look|check|browse|find)\\b.{0,30}\\b(?:the web|online|the internet|on google)\\b|^(?:search|google|look up)\\b|" +
            "\\b(?:busca|buscar|mira)\\b.{0,30}\\b(?:internet|la web|google|en linea)\\b|^busca\\b|" +
            "\\b(?:such|suche|google|schau)\\b.{0,30}\\b(?:internet|web|online|google)\\b|^(?:such|suche)\\b",
    )
    private val offline = Regex(
        "\\b(?:sans|pas|ni)\\b.{0,20}\\b(?:internet|web|recherche en ligne)\\b|\\b(?:without|no|don't|do not)\\b.{0,20}\\b(?:internet|web|searching)\\b|" +
            "\\bsin (?:usar )?(?:internet|buscar)\\b|\\bohne (?:internet|web|suche)",
    )
    internal val smallTalk = Regex(
        "^(?:(?:bonjour|bonsoir|salut|coucou|hello|hi|hey|hola|hallo|merci(?: beaucoup)?|thanks|thank you|gracias|danke|oui|non|nan|yes|no|nope|nein|ja|si|ok|okay|d'accord|" +
            "super|cool|parfait|bravo|au revoir|bye|bonne nuit|good (?:morning|evening|night)|pico|ca va|(?:comment )?(?:ca va|vas[- ]tu|" +
            "tu vas|allez[- ]vous)|how are you(?: doing)?|que tal|como estas|wie geht'?s?(?: es dir)?|aujourd'hui|ce soir|today|tonight|" +
            "hoy|heute|bien|et toi)[\\s,.!?]*)+$",
    )

    /** The text to work on is in the message itself: nothing to look up. */
    private val ownText = Regex(
        "^(?:peux[- ]tu |tu peux |please |can you |could you |puedes |kannst du )?(?:me |m')?" +
            "(?:tradui|translate|traduc|ubersetz|corrig|correct |reecri|reformul|rewrite|rephrase|paraphras|korrigier|proofread)",
    )

    private val social = Regex(
        "^(?:(?:bonjour|bonsoir|salut|coucou|hello|hi|hey|hola|hallo|merci(?: beaucoup| bien)?|thanks(?: a lot)?|thank you(?: very much)?|gracias|muchas gracias|danke(?: schon)?|" +
            "au revoir|bye|bonne (?:nuit|journee|soiree)|good (?:morning|evening|night)|pico|a (?:toi|toi aussi)|(?:comment )?(?:ca va|vas[- ]tu)|how are you)[\\s,.!?]*)+$",
    )

    /** "merci", "retiens que...", "traduis « ... »": the messages before it say nothing about it, and a small model answers them again. */
    internal fun standsAlone(text: String): Boolean {
        val t = WebWords.fold(text).trim()
        return social.matches(t) || (MemoryTags.rememberIntent(text) != null && !isFollowUp(t)) || (ownText.containsMatchIn(t) && t.any { it in ":\"«“" })
    }

    /** (Folded) a text to translate or to correct. */
    internal fun isRewording(t: String): Boolean = ownText.containsMatchIn(t)

    /** (Folded) a text to write, translate or correct: what it talks about is not a question. */
    internal fun isTextWork(t: String): Boolean = ownText.containsMatchIn(t) || creation.containsMatchIn(t)

    /** A joke, a poem or a letter that does not talk about the messages before it. */
    internal fun isNewText(text: String): Boolean = WeakAnswer.asksText(text) && !isFollowUp(WebWords.fold(text).trim())

    /** Something to invent or write: the web only helps when the subject is the news of the day. */
    private val creation = Regex(
        "^(?:peux[- ]tu |tu peux |please |can you |could you |puedes |kannst du )?(?:me |m')?" +
            "(?:ecri|redige|compose|invente|imagine|raconte|dessine|cree|genere|code|programme|write|draft|create|generate|draw|tell me a |" +
            "make (?:me )?a|escrib|redacta|inventa|dibuja|crea|schreib|erfinde|zeichne|erstell)",
    )
    private const val FRESH =
        "\\bactualites?\\b|\\bl'actu\\b|\\bnews\\b|\\bnoticias\\b|\\bnachrichten\\b|\\bmeteo\\b|\\bweather\\b|\\bwetter\\b|\\bbourse\\b|\\bstock price|\\bbitcoin\\b"
    private val fresh = Regex(FRESH)
    private const val LOCAL =
        "\\bmeteo\\b|\\bweather\\b|\\bwetter\\b|\\bclima\\b|${ToolIntent.SKY}|\\bnear me\\b|\\bnearby\\b|pres de (?:moi|chez)|autour de moi|" +
            "in der nahe|cerca de mi|\\bhoraires? (?:de|du|des|d'|la|le)\\b|\\bouverte?s? (?:le|la|ce|cette|aujourd|demain|maintenant|a|jusqu|dimanche|lundi|quand)\\b|\\best[- ](?:il |elle |ce )?ouverte?\\b|\\bopening hours\\b|\\boffnungszeiten\\b"
    private val local = Regex(LOCAL)
    private val needs = Regex(
        "$LOCAL|$FRESH|\\btemperature|" +
            "\\bderni(?:er|ere)s? (?:version|modele|nouvelle|film|album|iphone|match|sortie|mise a jour|resultat)|" +
            "\\bactuel(?:le)?s?\\b|\\bactuellement\\b|\\blatest\\b|\\bnewest\\b|\\bcurrent(?:ly)?\\b|" +
            "\\baktuell|\\bneueste|" +
            "\\bultim[oa]s? (?:version|noticia|modelo)|\\bprix (?:de|du|d'|des|actuel)|\\bcombien coute|\\bcout(?:e|ent)[- ]|\\bcours (?:de|du) (?:l'|la )?" +
            "(?:action|or|euro|dollar|bourse)|\\bprices?\\b|\\bhow much (?:is|does|are)\\b|\\bpreis\\b|\\bkostet\\b|\\bprecio\\b|\\bcuesta\\b|\\bscores?\\b|" +
            "\\bresultats? (?:du|de la|des|d')|\\bmatch\\b|\\bclassement\\b|\\belections?\\b|\\b20(?:2[5-9]|3[0-9])\\b|" +
            "\\bdate de sortie\\b|\\brelease date\\b|\\b(?:quand|when|cuando|wann)\\b.{0,30}\\b(?:sort|sortira|release|come out|sale|erscheint)\\b|" +
            "\\bsorti\\w*\\b.{0,30}\\bquand\\b|\\b(?:deja|pas encore|toujours pas) (?:sorti|disponible|annonce)|\\b(?:already|not yet|still not) (?:out|released|available)\\b|\\bbereits erschienen\\b|\\bya (?:salio|ha salido)\\b|" +
            "\\b(?:president|premier ministre|prime minister|ceo|pdg|bundeskanzler)\\b.{0,30}\\?",
    )

    /** "Who plays tonight?" is news. "I am tired today" and "three ideas for tonight" are not. */
    private val moments = Regex(
        "\\b(?:aujourd'hui|ce soir|demain|hier|maintenant|en ce moment|cette (?:semaine|annee)|ce (?:mois|week-end)|today|tonight|tomorrow|yesterday|right now|" +
            "this (?:week|month|year)|heute|morgen|gestern|jetzt|hoy|manana|ayer|ahora)\\b",
    )
    private val asking = Regex(
        "\\?|^(?:et |and |y |und )?(?:qui|que|quoi|quel(?:le)?s?|qu'|est-ce|ou|quand|comment|combien|pourquoi|il|y a|c'est|what|who|when|where|which|how|why|is|are|will|does|did|" +
            "was|wer|wann|wo|wie|welche[rs]?|gibt|quien|cuando|donde|cual|hay)\\b",
    )

    /** What a thing is, why it happens: the tiniest models get even this wrong. */
    private val meaning = Regex(
        "^(?:et |and |dis[- ]moi |explique[rz]?(?:[- ]moi)? |explain |tell me )?(?:c'est quoi|qu'est[- ]ce (?:que|qu')|pourquoi (?:le|la|les|l'|on|il)|comment (?:fonctionne|marche|se forme)|" +
            "what (?:is|are) |why (?:is|are|do|does) |how (?:does|do) |que es |que son |por que |was ist |warum )",
    )

    /** Precise facts (who, when, where, how many): a small model invents them. */
    private val fact = Regex(
        "^(?:et |and |dis[- ]moi |tell me )?(?:qui (?:est|etait|a|sont|joue)|c'est qui|quand|depuis quand|ou (?:est|se trouve|sont)|combien (?:de|d'|mesure|pese)|" +
            "quelle? (?:est (?:la|le|l')|age|taille|hauteur|population)|en quelle annee|who|when|where (?:is|are|was)|how (?:many|tall|old|big|far|long is)|" +
            "what (?:is|was) the|which|quien|cuando|donde (?:esta|queda)|cuant[oa]s|cual es|wer|wann|wo (?:ist|liegt)|wie (?:viele|hoch|alt|gross|weit)|" +
            "was ist (?:der|die|das))\\b",
    )

    /** "un tableau des saisons de Fortnite": a list of real things, which no model knows by heart. */
    private val listing = Regex(
        "\\b(?:tableau|liste|chronologie|comparatif|historique|table|list|timeline|comparison|tabla|lista|tabelle|ubersicht)\\s+" +
            "(?:(?:complete?|detaillee?|recapitulatif|full|complete) )?(?:de|des|du|d'|sur|avec|of|about|with|all|sobre|mit|uber|von|der)\\b",
    )
    private val invented = Regex(
        "\\b(?:idees?|courses|taches|prenoms?|noms? (?:de|pour)|repas|menus?|exercices?|questions?|phrases?|mots?|verbes?|conjugaison|multiplication|" +
            "synonymes?|menage|valise|cadeaux?|budget|ideas?|shopping|tasks?|names|meals?|exercises?|sentences|words|verbs|synonyms|packing|gifts?|" +
            "compras|tareas|nombres|comidas|ejercicios|frases|palabras|ideen|einkauf|aufgaben|namen|ubungen|satze|worter)\\b",
    )

    /** About this chat or the person, not the world. */
    private val personal = Regex(
        "\\b(?:mon|ma|mes|moi|tu|toi|ton|ta|tes|je|j'ai|m'appelle|my|your|you|i|mi|mis|tuyo|mein|meine|dein|deine|ich|du)\\b",
    )

    /** Long pasted texts are judged by their start and end, where the question is. */
    private fun core(text: String): String {
        val t = WebWords.fold(text.replace(code, " ")).trim()
        return if (t.length <= 700) t else t.take(350) + " \n " + t.takeLast(250)
    }

    /** Subjects that a search cannot do anything with. */
    private val vague = setOf("", "recette", "recettes", "recipe", "receta", "rezept")

    /**
     * True when [text] should be answered with the web. [previous]: messages before it. [small]: a model that
     * invents facts, so they are looked up too. [tiny]: it does not even know what things are. [always]: the web button is on, only messages with nothing to look up are left out.
     */
    fun needsWeb(text: String, previous: List<ChatMessage> = emptyList(), small: Boolean = false, always: Boolean = false, tiny: Boolean = false): Boolean {
        val t = core(text)
        val kind = ChatTopic.kind(text, previous)
        return when {
            t.isEmpty() || offline.containsMatchIn(t) || smallTalk.matches(t) -> false
            // "vérifie", "non, pour Fortnite": about what was said before.
            kind == MessageKind.CHECK -> !ChatTopic.onlyAsked(previous) && WebWords.fold(ChatTopic.subject(previous)) !in vague
            kind == MessageKind.UNCLEAR || kind == MessageKind.REWORK -> false
            kind == MessageKind.CORRECTION && previous.takeLast(4).any { it.sources.isNotEmpty() } -> true
            // "non, pour Fortnite" after a question of facts that was not looked up.
            kind == MessageKind.CORRECTION && previous.indexOfLast { it.role == ChatRole.USER }.let { at -> at >= 0 && needsWeb(previous[at].text, previous.take(at), small, always, tiny) } -> true
            asked.containsMatchIn(t) -> true
            ownText.containsMatchIn(t) -> false
            always -> true
            listing.containsMatchIn(t) && !invented.containsMatchIn(t) && !personal.containsMatchIn(t.replace(forMe, " ")) && text.length < 160 && ':' !in text -> true
            creation.containsMatchIn(t) -> fresh.containsMatchIn(t)
            needs.containsMatchIn(t) && !invented.containsMatchIn(t) && !(mine.containsMatchIn(t) && !world.containsMatchIn(t)) -> true
            isName(text) && Calculator.find(text) == null -> true
            small && compared.containsMatchIn(t) && product.containsMatchIn(text) && !personal.containsMatchIn(t.replace(forMe, " ")) -> true
            moments.containsMatchIn(t) && asking.containsMatchIn(t) && !invented.containsMatchIn(t) && !personal.containsMatchIn(t) -> true
            isFollowUp(t) && previous.lastOrNull { it.role == ChatRole.ASSISTANT }?.sources.orEmpty().isNotEmpty() -> true
            // "combien de temps ca prend ?" after a recipe: the chat holds the answer.
            isFollowUp(t) && previous.isNotEmpty() -> false
            else -> ((small && fact.containsMatchIn(t)) || (tiny && meaning.containsMatchIn(t))) && !personal.containsMatchIn(t) && Calculator.find(text) == null
        }
    }

    /** "mon travail actuel", "les résultats de mon examen": the web knows nothing about them. */
    private val mine = Regex("\\b(?:mon|ma|mes|my|mein|meine[rn]?|mi|mis)\\b")
    private val world = Regex("$LOCAL|$FRESH|\\bprix\\b|\\bprices?\\b|\\bcombien coute|\\bhow much\\b|\\bpreis\\b|\\bkostet\\b|\\bprecio\\b|\\bcuesta\\b|\\bderni(?:er|ere)s? version|\\blatest\\b|\\bpresident\\b")

    /** "c'est mieux une PS5 ou une Xbox ?": two products, whose features a small model mixes up. */
    private val compared = Regex("\\b(?:mieux|meilleure?s?|better|best|mejor|besser|vs|versus|differences?|diferencias?|unterschiede?|compar\\w*|ou|or|oder)\\b")
    private val product = Regex("\\b\\p{L}+\\d+\\w*\\b|\\b\\p{Lu}{2,}\\b|\\b(?i:iphone|galaxy|pixel|xbox|playstation|switch|windows|macbook|ipad|rtx)\\b")

    /** "GTA 6 ?", "Elon Musk ?": only a name. What it is and where it stands today cannot be guessed. */
    private fun isName(text: String): Boolean {
        val said = text.trim()
        if (!said.endsWith('?') || said.length > 40 || ',' in said || ':' in said) return false
        val words = said.trimEnd('?', ' ', '\u00A0', '\u202F').split(Regex("\\s+"))
        if (words.size !in 1..4 || WebWords.keywords(said).size != words.size || !words.first().first().isLetter()) return false
        if (words.any { WebWords.fold(it) in ChatTopic.format } || invented.containsMatchIn(WebWords.fold(said))) return false
        val capitals = words.count { it.first().isUpperCase() }
        return (words.size > 1 && words.drop(1).any { w -> w.all(Char::isDigit) } && words.first().length > 2) || words.any { w -> w.any(Char::isDigit) && w.any(Char::isLetter) } || capitals >= 2 || words.any { w -> w.length in 2..5 && w.all(Char::isUpperCase) }
    }

    private val forMe = Regex("[- ](?:moi|me|mir)\\b")

    // ---- Query

    private val opening = Regex(
        "^(?:(?:bonjour|bonsoir|salut|coucou|hello|hi|hey|hola|hallo|ok|okay|alors|du coup|stp|svp|please|pico|et|and|so|und|y)\\b[\\s,.!:]*|" +
            "(?:s'il (?:te|vous) plait|por favor|bitte)[\\s,.!:]*|" +
            "(?:est-ce que )?(?:tu peux|peux[- ]tu|pourrais[- ]tu|pouvez[- ]vous|tu pourrais|can you|could you|puedes|kannst du)\\s+|" +
            "(?:je (?:veux|voudrais|aimerais) (?:savoir|connaitre)|j'aimerais (?:savoir|connaitre)|i (?:want|would like) to know|i'd like to know|" +
            "quiero saber|ich mochte wissen)\\s+|" +
            "(?:me |m')?(?:dis|dire|donne|donner|trouve|trouver|indique|tell|give|show|find|dime|dame|sag|zeig)(?:[- ](?:moi|me|mir))\\s+|" +
            "me (?:dire|donner|trouver)\\s+|" +
            "(?:fai[st]|faire|ecri[st]|cree|genere|montre|make|write|create|haz|mach)[- ](?:moi|me|mir)\\s+|" +
            "(?:fais|fait|faire)(?:[- ]moi)? une recherche\\s+|" +
            "(?:cherche|chercher|recherche|rechercher|verifie|verifier|regarde|regarder|search|look up|look|check|google|browse|busca|buscar|such|suche)" +
            "(?:[- ](?:moi|me|for|up))?\\s+|" +
            "(?:sur|dans) (?:le |l')?(?:web|internet|google|net)\\s*|(?:the web|online|the internet|on google|en internet|en la web|en ligne|im internet|im web)\\s*|" +
            "(?:pour (?:savoir|trouver|voir)|for|about|a propos de|if|si|ob|nach)\\s+)",
    )
    private val closing = Regex(
        "[\\s,]*(?:s'il (?:te|vous) plait|stp|svp|merci(?: d'avance)?|please|thanks|thank you|por favor|gracias|bitte|danke|" +
            "(?:sur|dans) (?:le |l')?(?:web|internet|google|net)|en ligne|on the (?:web|internet)|online|on google|en internet|im internet)[\\s.!?]*$",
    )
    private val sentenceEnd = Regex("(?<=[.!?\\n])\\s+|\\n+")
    private val yearHelps = Regex(
        "\\bderni(?:er|ere)s?\\b|\\bactuel|\\bprix\\b|\\bnouve(?:au|lle)|\\blatest\\b|\\bnewest\\b|\\bcurrent|\\bprices?\\b|\\baktuell|\\bneueste|\\bpreis\\b|\\bultim[oa]\\b|\\bprecio\\b",
    )
    private val year = Regex("\\b(?:1[5-9]|20)\\d\\d\\b")
    private const val MAX_WORDS = 16

    /** Search query for [text]: the question without the politeness, with what a follow-up leaves unsaid. */
    fun query(text: String, previous: List<ChatMessage> = emptyList()): String {
        val full = when (ChatTopic.kind(text, previous)) {
            MessageKind.CHECK, MessageKind.REWORK, MessageKind.UNCLEAR -> ChatTopic.subject(previous).ifEmpty { bare(text) }
            MessageKind.CORRECTION -> bare(ChatTopic.corrected(text)).let { join(it, ChatTopic.spelled(it, previous), previous) }
            MessageKind.OTHER -> bare(text).let { own -> if (listing.containsMatchIn(WebWords.fold(own))) ChatTopic.words(own).joinToString(" ").ifEmpty { own } else own }.let { if (isFollowUp(WebWords.fold(text).trim())) join(it, it, previous) else ChatTopic.spelled(it, previous) }
        }
        return dated(augment(full))
    }

    /** The subject of the last messages, then [own] (its corrected form [shown]). */
    private fun join(own: String, shown: String, previous: List<ChatMessage>): String {
        val at = previous.indexOfLast { it.role == ChatRole.USER }
        val last = previous.getOrNull(at)?.text.orEmpty()
        val complete = at >= 0 && ChatTopic.kind(last, previous.take(at)) == MessageKind.OTHER && !isFollowUp(WebWords.fold(last).trim())
        return "${subject(if (complete) ChatTopic.spelled(last, previous) else ChatTopic.subject(previous), "$own $shown")} $shown".trim()
    }

    private fun dated(q: String): String {
        val f = WebWords.fold(q)
        return if (yearHelps.containsMatchIn(f) && !year.containsMatchIn(f)) "$q ${localDateTimeString().take(4)}" else q
    }

    internal fun bare(text: String): String {
        val whole = text.replace(code, " ").trim()
        // "il est déjà sorti, regarde sur internet": the order is not what to search.
        val plain = order.find(WebWords.fold(whole))?.let { whole.removeRange(it.range).trim() }?.takeIf { it.length > 2 } ?: whole
        // Long message: the question is what matters.
        val sentences = plain.split(sentenceEnd).map { it.trim() }.filter { it.isNotEmpty() }
        var q = if (plain.length <= 120) plain.replace('\n', ' ') else sentences.lastOrNull { it.endsWith('?') } ?: sentences.firstOrNull().orEmpty()
        while (true) {
            val f = WebWords.fold(q)
            val start = opening.find(f)?.value?.length ?: 0
            val end = closing.find(f)?.range?.first ?: q.length
            val cut = if (start < end) q.substring(start, end).trim() else ""
            if (cut.length < 2 || cut == q) break
            q = cut
        }
        val words = q.trim { it.isWhitespace() || it in "?!.,;:\"«»" }.split(Regex("\\s+"))
        return if (words.size <= MAX_WORDS) words.joinToString(" ") else WebWords.keywords(q).take(MAX_WORDS).joinToString(" ")
    }

    private val followStart = Regex("^(?:et|and|y|und|mais|but|what about|how about|ok et|sinon)\\b")
    private val pronoun = Regex(
        "\\b(?:il|elle|ils|elles|lui|leur|celui-ci|celle-ci|cela|ca|it|its|he|she|they|him|his|them|their|sie|ihn|ihm|ella|ellos|ellas)\\b",
    )
    /** "il" that stands for nothing: "fait-il beau", "il y a". */
    private val impersonal = Regex(
        "\\b(?:fait|faut|pleut|neige|y a-t|reste-t|est|sera|fera|pleuvra)[- ]il\\b|\\bqu'il fai[ts]?\\b|\\bqu'il fera\\b|\\bil (?:y a|faut|fait|pleut|va (?:pleuvoir|neiger|faire)|est (?:\\d|quelle heure|tard|tot|midi|minuit|possible|vrai|important))|" +
            "\\b(?:is|will|does) it (?:rain|snow|cold|hot|sunny|be)\\b|\\bca va\\b|\\bca (?:veut dire|marche)\\b",
    )

    /** True when a (folded) message makes sense only with the one before it: "et demain ?", "how old is she?". */
    internal fun isFollowUp(t: String): Boolean {
        if (t.length > 90) return false
        if (followStart.containsMatchIn(t) && t.count { it == ' ' } < 8) return true
        // A name in the sentence can be what the pronoun means, but the subject before it rarely hurts.
        return pronoun.containsMatchIn(t.replace(impersonal, " "))
    }

    private val moment = setOf("aujourd", "hui", "demain", "hier", "soir", "today", "tomorrow", "tonight", "yesterday", "heute", "morgen", "gestern", "hoy", "manana", "ayer")
    private val placed = Regex("\\b(a|en|au|in|for|pour|para|fur) (\\p{Lu}[\\p{L}'-]*(?: \\p{Lu}[\\p{L}'-]*)*)")

    /** What the question [before] was about, without what [now] replaces (another day, another town). */
    private fun subject(before: String, now: String): String {
        var q = bare(before).replace('à', 'a')
        placed.find(now.replace('à', 'a'))?.let { new ->
            placed.findAll(q).lastOrNull { it.groupValues[1] == new.groupValues[1] }?.let { q = q.removeRange(it.range) }
        }
        val said = WebWords.keywords(now).map(WebWords::fold)
        return WebWords.keywords(q).filter { val f = WebWords.fold(it); f !in moment && f !in said && f !in ChatTopic.format }.take(8).joinToString(" ")
    }

    /** True when the query should be written by the model, if it is good enough: long or incomplete messages. */
    fun isHard(text: String, previous: List<ChatMessage> = emptyList()): Boolean =
        text.length > 160 || (ChatTopic.kind(text, previous) == MessageKind.OTHER && isFollowUp(WebWords.fold(text).trim()))

    /** Adds the city to local questions ("météo" -> "météo Mulhouse"). */
    fun augment(query: String): String {
        val city = if (Prefs.locationEnabled.value) ChatHooks.place()?.city.orEmpty() else ""
        if (city.isEmpty() || !local.containsMatchIn(WebWords.fold(query)) || query.contains(city, ignoreCase = true)) return query
        // "météo à Paris": a place is already there.
        return if (placed.containsMatchIn(query.replace('à', 'a'))) query else "$query $city"
    }
}

/** "[[search: query]]" tags written by the model when it decides to look something up. */
object SelfSearch {
    private val tag = Regex("\\[\\[search:\\s*([^\\]]*?)\\]\\]")

    fun hasTag(s: String): Boolean = tag.containsMatchIn(s)

    fun queries(s: String): List<String> = tag.findAll(s)
        .map { it.groupValues[1].replace("\"", "").trim() }
        .filter { it.length in 3..100 }
        .distinct().take(3).toList()
}
