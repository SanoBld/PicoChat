package com.picochat.app.domain

import com.picochat.app.platform.PhoneSource

/**
 * Is a message really asking for the weather, a score, a map, the phone or a file? No AI is used here.
 * One word is never enough: "résultats scolaires" is not a match, "à quel temps est ce verbe" is not the weather.
 * When in doubt no tool starts, and the AI simply answers. Every pattern reads text without accents ([WebWords.fold]).
 */
internal object ToolIntent {
    private const val MAX_LENGTH = 240
    private const val DAY = "aujourd'hui|demain|ce soir|ce matin|cette (?:semaine|nuit|apres-midi)|ce week-?end|hier|today|tomorrow|tonight|this (?:week|weekend|morning|evening)|yesterday|" +
        "hoy|manana|ayer|esta (?:semana|noche|tarde)|heute|morgen|gestern|diese woche|(?:lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|monday|tuesday|wednesday|thursday|friday|saturday|sunday)"

    /** Ready to be read, or null when the message is a text to write, to translate or a long paste: it only talks about the subject. */
    private fun ask(q: String): String? {
        val t = WebWords.fold(q).replace('’', '\'').trim()
        return t.takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH && "```" !in it && !WebIntent.isTextWork(it) }
    }

    /** "comment désactiver...", "what is a ...": an explanation is wanted, not the thing itself. */
    private val explain = Regex(
        "^(?:comment|pourquoi|a quoi (?:sert|servent)|(?:c'est quoi|qu'est[- ]ce qu(?:e|'))\\s*(?:c'est )?(?:que )?(?:un|une|le|la|les|l'|des)\\b|how|why|what(?:'s| is| are) (?:an?|the)\\b|" +
            "como|por que|que es (?:un|una|el|la)\\b|wie|warum|was ist (?:ein|eine|der|die|das)\\b)",
    )

    // ---- Weather

    /** Said as "quel temps", never as the time that passes or the tense of a verb. */
    const val SKY = "\\bquel temps (?:fait|fera|faisait|il (?:fait|fera|va faire)|va[- ]|est prevu|prevoi|(?:a|pour|en|sur|ce|cette|demain|aujourd)\\b)|\\btemps qu'il (?:fait|fera|va faire)\\b|\\btemps prevu\\b"
    private val weather = Regex(
        "\\bmeteo\\b|\\bweather\\b|\\bwetter(?:bericht|vorhersage)?\\b|$SKY|\\bprevisions? meteo|\\bclima (?:de|en|para|hoy|manana|hace)\\b|\\b(?:el|que) clima\\b|\\bque tiempo (?:hace|hara)\\b|" +
            "\\b(?:va-t-il|il va|va) (?:pleuvoir|neiger)\\b|\\b(?:fait|fera)[- ]t?-?il (?:beau|chaud|froid|bon)\\b|\\b(?:will it|is it going to) (?:rain|snow)\\b",
    )
    private val notWeather = Regex(
        "\\b(?:app(?:li(?:cation)?s?)?|site|api|widget|station|ballon|carte|histoire|metier|presenta\\w+|code|script|extension) (?:de (?:la )?|d'une? )?meteo\\b|\\bweather (?:app|api|widget|station|balloon|site|girl|man)\\b|" +
            "\\bunder the weather\\b|\\bclima (?:laboral|politico|social|de (?:trabajo|tension|confianza))\\b|" +
            "\\b(?:comment|how|como|wie)\\b.{0,25}\\b(?:fonctionne|marche|fait-on|faites?|calcule|prevoi\\w*|works?|made|predict\\w*|funciona|funktioniert)\\b|" +
            "\\b(?:a|au) quel temps (?:est|sont|faut)\\b",
    )

    fun weather(q: String): Boolean = ask(q)?.let { weather.containsMatchIn(it) && !notWeather.containsMatchIn(it) && !explain.containsMatchIn(it.replace(Regex("^(?:how|what)(?:'s| is) (?:the|it)\\b|^comment (?:est|sera)\\b|^como (?:esta|estara)\\b|^wie (?:ist|wird)\\b|^c'est quoi la meteo\\b(?! \\?*$)"), "")) } == true

    private val place = Regex("(?<![\\p{L}'])(?:à|a|au|aux|in|en|for|pour|para|de|im|sur|at|of)\\s+(\\p{L}[\\p{L}'’\\-]*(?:\\s+\\p{L}[\\p{L}'’\\-]*){0,3})", RegexOption.IGNORE_CASE)
    private val bareCity = Regex("^(?:la )?(?:meteo|weather|wetter|clima)\\s+(\\p{L}[\\p{L}'\\-]*(?:\\s+\\p{L}[\\p{L}'\\-]*){0,2})")
    private val cityEnd = Regex(
        "(?:^|\\s+)(?:$DAY|maintenant|now|jetzt|ahora|en ce moment|right now|pour|for|para|fur|cette|ce|cet|et|and|y|und|ou|or|dans|sur|avec|with|stp|svp|s'il|please|bitte|por|est|is|a|au|en|in|" +
            "prochain|next|la semaine|this|on|the|quand|when|si|if|vers|le|les|de|du|des)(?:\\s.*)?$",
    )
    private val articlePlace = Regex("^(?:la|le|les|los|las|el|the|den) \\p{L}[\\p{L}'-]*")
    private val notPlaces = (
        "moi toi lui nous vous ce cet cette ces mon ma mes ton ta tes son sa ses notre votre un une des la le les du l'apres-midi quel quelle quoi savoir voir aller sortir faire partir me my your our " +
            "this that these the a an it semaine semana woche week weekend week-end journee soiree matin matinee soir nuit jour jours mois annee heure heures maintenant demain hier plage region ville maison pays " +
            "dehors exterieur ete hiver printemps automne summer winter spring autumn verano invierno sommer general moment janvier fevrier mars avril mai juin juillet aout septembre octobre novembre decembre " +
            "january february march april may june july august september october november december prochaine prochains prochain next real tiempo vacances vacation velo pied voiture randonnee rando footing " +
            "ici here aqui hier chez outside heure prevue prevu dernier derniere bref direct gros detail mi mis esta este"
        ).split(' ').toSet() - "nice"

    /** The town a weather question names, or null: the position of the phone is used then. */
    fun city(q: String): String? {
        val text = q.replace(Regex("[?!.,;:()\"]"), " ").replace(Regex("\\s+"), " ").trim()
        fun pick(raw: String): String? {
            val folded = WebWords.fold(raw).replace('’', '\'')
            val lead = articlePlace.find(folded)?.value
            // "La Rochelle", not "la semaine"
            val from = if (lead != null && lead.substringAfter(' ') !in notPlaces) lead.indexOf(' ') + 1 else 0
            val rest = folded.substring(from)
            if (from == 0 && rest.substringBefore(' ') in notPlaces) return null
            if (Regex("^(?:$DAY)\\b").containsMatchIn(rest)) return null
            val end = from + (cityEnd.find(rest)?.range?.first ?: rest.length)
            return raw.substring(0, end).trim().takeIf { it.length >= 2 && end > from }
        }
        // Each preposition is tried: "la météo de demain à Lille".
        var at = 0
        while (true) {
            val m = place.find(text, at) ?: break
            m.groups[1]?.value?.let(::pick)?.let { return it }
            at = m.range.first + 1
        }
        val bare = bareCity.find(WebWords.fold(text))?.groups?.get(1) ?: return null
        return pick(text.substring(bare.range))
    }

    // ---- Scores

    private const val SPORT = "\\bligue (?:1|2|des champions|europa)\\b|\\b(?:champions|premier|europa) league\\b|\\bliga\\b|\\bbundesliga\\b|\\bserie a\\b|\\bnba\\b|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bfoot(?:ball)?\\b|" +
        "\\bsoccer\\b|\\bfutbol\\b|\\bfussball\\b|\\bbasket(?:ball)?\\b|\\bhockey\\b|\\bbaseball\\b|\\bequipe\\b|\\bequipo\\b"
    private val sport = Regex(SPORT)
    private val scoreStrong = Regex("\\bscores?\\b|\\bmatch(?:s|es)?\\b|\\bpartido\\b|\\bspielstand\\b|\\bmarcador\\b")
    private val scoreWeak = Regex("\\bresultats?\\b|\\bresults?\\b|\\bresultados?\\b|\\bergebnis(?:se)?\\b|\\bspiel\\b|\\bgame\\b")
    private val won = Regex(
        "\\b(?:qui|who|quien|wer|est-ce que|did|has|have|hat)\\b.{0,30}\\b(?:gagne|perdu|won|win|lost|lose|gano|ganado|gewonnen|verloren)\\b|\\ba[- ]t[- ](?:il|elle)?.{0,3}(?:gagne|perdu)\\b|" +
            "^(?:le |la |l'|les |the )?[\\p{L}' -]{2,25} (?:a|ont) (?:gagne|perdu)\\b.{0,12}\\?",
    )
    private val versus = Regex("\\p{L}{2,} ?(?:-| vs\\.? | contre | against | versus | gegen | contra ) ?\\p{L}{2,}")

    /** Results of something else than a sport. */
    private val notSport = Regex(
        "\\bscolaires?\\b|\\bexamens?\\b|\\bexams?\\b|\\bbac\\b|\\bbrevet\\b|\\bconcours\\b|\\becoles?\\b|\\blycee\\b|\\bcollege\\b|\\bschool\\b|\\bpartiels?\\b|\\bbulletin|\\bnotes?\\b|\\bgrades?\\b|\\betud\\w+|" +
            "\\banalyses?\\b|\\bsang\\b|\\bblood\\b|\\bprise de sang\\b|\\bmedic\\w+|\\btests?\\b|\\birm\\b|\\belections?\\b|\\bvotes?\\b|\\bsondages?\\b|\\bloto\\b|\\blottery\\b|\\bloterie\\b|\\beuromillions?\\b|" +
            "\\brecherche\\b|\\bsearch\\b|\\benquete\\b|\\bsurvey\\b|\\bexperiences?\\b|\\bexperiment\\w*|\\bcalculs?\\b|\\bequation\\b|\\bfinanci\\w+|\\bentreprise\\b|\\bcredits?\\b|\\bqi\\b|\\biq\\b|\\btoeic\\b|\\btoefl\\b|" +
            "\\btinder\\b|\\bargent\\b|\\bmoney\\b|\\bsalaire\\b|\\bguerre\\b|\\bwar\\b|\\bregex\\b|\\bpattern\\b|\\bschul\\w*|\\bprufung\\w*|\\bescolar\\w*|\\bexamen\\b|\\bwahl\\w*|\\belecciones\\b|\\bstage\\b|\\bentretien\\b|\\binterview\\b|" +
            "\\bregles?\\b|\\brules\\b|\\bbillets?\\b|\\btickets?\\b|\\bvideo games?\\b|\\bjeux? video\\b",
    )
    private val oldYear = Regex("\\b(?:1[89]\\d\\d|20[01]\\d|202[0-5])\\b")

    /** True when the words of [q] are about a match. The names of the teams are checked with the matches of the day. */
    fun score(q: String): Boolean {
        val t = ask(q) ?: return false
        if (notSport.containsMatchIn(t) || oldYear.containsMatchIn(t) || explain.containsMatchIn(t)) return false
        return scoreStrong.containsMatchIn(t) || won.containsMatchIn(t) || (scoreWeak.containsMatchIn(t) && (sport.containsMatchIn(t) || versus.containsMatchIn(t) || Regex("\\b(?:$DAY)\\b").containsMatchIn(t) || Regex("^(?:le |les |the )?(?:resultats?|results?) (?:du |de |des |d'|of )?[\\p{L}-]+(?: [\\p{L}-]+){0,2}\\s*\\??$").containsMatchIn(t)))
    }

    private val scoreStop = (
        "score scores resultat resultats result results match matchs matches gagne perdu won win lost resultado resultados ergebnis ergebnisse spiel partido game les des the quel quelle quels est fait hier " +
            "aujourd hui ce soir last night today dernier derniere contre versus vs against gegen contra live direct sur pour entre dans une avec about what did how who qui que quoi mes mon ses son nos vos leur leurs " +
            "meme voir peuvent parents donne moi dis tell give show and mais pas plus tout tous toute was were are has have ont ils elle elles nous vous you your his her new san los las saint city united club " +
            "real state angeles york sport sports team teams equipe foot football basket hockey der die das hat wer wie gewonnen demain tomorrow yesterday"
        ).split(' ').toSet()

    /** Names of teams that are also everyday words: they count only as a name ("Nice", "score de nice"). */
    private val everyday = (
        "nice real magic heat jazz thunder wild stars kings jets bills reds nets suns bulls bucks hawks spurs lions bears eagles giants saints rams browns chiefs colts texans titans vikings packers cowboys patriots " +
            "blues sharks flames devils ducks oilers penguins panthers hurricanes lightning predators capitals twins angels tigers royals brewers pirates cubs mets rays padres orioles nationals guardians " +
            "warriors rockets pistons clippers grizzlies pelicans timberwolves wizards raptors hornets cavaliers nuggets mavericks paris inter union sporting athletic racing forest villa palace " +
            "washington dallas phoenix charlotte orlando wolves golden bay green island islanders rangers utah tampa orleans kansas"
        ).split(' ').toSet()
    private val word = Regex("[\\p{L}\\p{N}]+")
    private val named = setOf("de", "du", "des", "d", "l", "of", "les", "contre", "vs", "against", "gegen", "versus", "le", "score", "scores", "match", "resultat", "resultats")

    /** The words of [q] that may name a team. */
    fun teams(q: String): List<String> {
        val words = word.findAll(q).map { it.value }.toList()
        return words.mapIndexedNotNull { i, w ->
            val f = CardService.plain(w)
            val before = words.getOrNull(i - 1)?.let(CardService::plain)
            f.takeIf { it.length >= 3 && it !in scoreStop && (it !in everyday || (i > 0 && w.first().isUpperCase()) || before in named) }
        }.distinct()
    }

    /** True when one of [tokens] is a whole word of the names of the teams. "mes" is not "Flames". */
    fun isTeam(tokens: List<String>, names: String): Boolean {
        val said = word.findAll(CardService.plain(names)).map { it.value }.toSet()
        return tokens.any { it in said }
    }

    // ---- Map

    private val where = Regex(
        "\\bou (?:suis[- ]je|je suis|on est|(?:je )?me trouve|sommes[- ]nous)(?=\\s*(?:[?.!,]|$|la\\b|maintenant\\b|actuellement\\b|exactement\\b|en ce moment\\b|sur la carte\\b))|" +
            "\\b(?:quelle est|c'est quoi|donne[rz]?|montre[rz]?|affiche[rz]?|voir|partage[rz]?)\\b.{0,12}\\bma position(?=\\s*(?:[?.!,]|$|actuelle|gps|exacte|sur (?:la|une) carte|stp|svp))|^ma position(?: actuelle| gps)?\\s*[?.!]*$|" +
            "\\bwhere (?:am i|are we)(?=\\s*(?:[?.!,]|$|now\\b|right now\\b|exactly\\b|on the map\\b))|\\b(?:what is|what's|show|give|share)\\b.{0,8}\\bmy (?:current )?location\\b|^my (?:current )?location\\s*[?.!]*$|" +
            "\\bwo bin ich(?=\\s*(?:[?.!,]|$|gerade\\b|jetzt\\b))|\\bdonde estoy(?=\\s*(?:[?.!,]|$|ahora\\b))",
    )

    fun where(q: String): Boolean = ask(q)?.let(where::containsMatchIn) == true

    private val travel = Regex(
        "\\bitineraires?\\b|\\btrajet\\b|\\b(?:la|une|quelle) route (?:de|pour|vers|entre|depuis|jusqu)|\\bchemin (?:pour|vers|de)\\b|\\b(?:comment|pour) (?:on |je |j'y )?(?:peut |peux )?(?:aller|vais|va|me rendre|se rendre|rejoindre)\\b|" +
            "\\bhow (?:do i|do you|to|can i|can we|do we) (?:get|go|drive|walk|travel|cycle) (?:to|from|home)\\b|\\b(?:route|directions?|way|trip) (?:to|from)\\b|\\bnavigate (?:to|from)\\b|" +
            "\\bwie komme ich\\b|\\bcomo (?:llego|voy|llegar|ir)\\b|\\bruta (?:de|a|desde|hasta)\\b",
    )

    fun travel(q: String): Boolean {
        val t = WebWords.fold(q).replace('’', '\'').trim()
        return t.length <= MAX_LENGTH && "```" !in t && !WebIntent.isRewording(t) && travel.containsMatchIn(t)
    }

    private val notDestination = Regex(
        "^(?:(?:le|la|les|l'|the|a|an|un|une|mon|ma|mes|my|son|sa|ses|ton|ta|tes) ?)?(?:mieux|bien|loin|plus|essentiel|fond|bout|sleep|bed|know|work|travail|boulot|point|heaven|paradis|enfer|hell|next level|level|talk|senior|junior|" +
            "settings?|parametres?|menu|page|screen|root|selle|toilettes?|toilet|pot|terre|lune|soleil|mars|earth|moon|sun|another|autre|be|do|make|be |do |school|ecole|reves?|end|top|bottom|start|debut|fin|zero|" +
            "success|succes|dieu|god|zu|dormir|exterieur|travers|pied|velo|voiture|train|avion|bus|cheval|jeun|perte|priorite|maturite)\\b",
    )

    /** "get to sleep", "aller à l'essentiel": not somewhere on a map. */
    fun isPlace(name: String): Boolean {
        val f = WebWords.fold(name).replace('’', '\'').trim()
        return f.length >= 2 && f.split(' ').size <= 7 && !notDestination.containsMatchIn(f)
    }

    private val map = Regex(
        "\\b(?:sur|dans) (?:la|une|ma) carte\\b|\\b(?:montre[rz]?|affiche[rz]?|ouvre|trace[rz]?|show|open|draw)\\b.{0,20}\\b(?:carte|map)\\b|\\bmarqueurs?\\b|\\bmarque[rz]? (?:un|une|le|la|les|l'|sur|ce|cet|cette|des)\\b|" +
            "\\b(?:place|ajoute|mets?|met)[rz]? (?:un|des|le) (?:point|repere)|\\bun point sur\\b|\\bon (?:the|a) map\\b|\\bauf der karte\\b|\\ben el mapa\\b",
    )
    private val otherCard = Regex(
        "\\bcartes? (?:bancaire|bleue|visa|de (?:visite|credit|paiement|fidelite|voeux|sejour|membre|transport)|d'(?:identite|anniversaire|invitation|embarquement)|graphique|mere|sim|sd|vitale|cadeau|grise|memoire|pokemon|son|reseau)\\b|" +
            "\\bmarqueurs? (?:tumora|biologi|genetique|temporel)",
    )

    /** The person wants something put on a map. */
    fun map(q: String): Boolean = (ask(q)?.let { map.containsMatchIn(it) && !otherCard.containsMatchIn(it) } == true) || MapService.askedRoute(q) != null

    // ---- Phone

    private val notifications = Regex(
        "\\b(?:mes|dernieres?|nouvelles?|quelles|lis|lire|resume|des|my|latest|last|new|any|read|meine|letzten?|mis|ultimas)\\b.{0,20}\\b(?:notifs?|notifications?|benachrichtigung(?:en)?|notificaciones)\\b|^(?:notifs?|notifications?)\\s*[?.!]*$",
    )
    private val messages = Regex(
        "\\b(?:mes|mon dernier|derniers?|nouveaux?|lis|lire|my|latest|last|new|unread|read|meine|letzten?|neue|mis|ultimos?)\\b.{0,20}\\b(?:sms|textos?|messages?|text messages?|nachrichten?|mensajes?)\\b|" +
            "\\b(?:sms|textos?|messages?)\\b.{0,12}\\b(?:recus?|received|non lus?)\\b|\\b(?:recu|got|received)\\b.{0,15}\\b(?:sms|textos?|messages?|texts?)\\b",
    )
    private val calendar = Regex(
        "\\b(?:mon|my|mein(?:e|en|em)?|mi) (?:agenda|calendrier|planning|emploi du temps|calendar|schedule|kalender|calendario)\\b|" +
            "\\b(?:mes|mon|ma|my|meine?|mis?|un|une|des|quels?|quelles?|what|which|welche|que|any|next|prochaine?s?)\\b.{0,14}\\b(?:rendez-vous|rdv|reunions?|evenements?|appointments?|meetings?|events?|termine?|citas?|reunion(?:es)?)\\b.{0,25}\\b(?:$DAY|prochaine?s?|prevus?|a quelle heure|quand)\\b|" +
            "\\b(?:$DAY|quand|a quelle heure|when|what time|wann|cuando|prochaine?s?|next|nachster?|proxim[oa])\\b.{0,25}\\b(?:mon|ma|mes|my|mein|meine|mi|mis|j'ai|un|une|des)?\\s?(?:rendez-vous|rdv|reunion|appointments?|meetings?|termine?|cita)\\b",
    )
    private val contact = Regex(
        "\\b(?:mes|mon|my|meine|mis) contacts?\\b|\\bcontacts? (?:de|d') ?(?!lentilles?\\b)\\p{L}|\\bphone number\\b|\\btelefonnummer\\b|\\bnumero de (?:tel\\w*|portable|mobile)\\b|\\btelephone (?:de|d'|du)\\b",
    )
    private val ofSomeone = Regex("\\b[nN]um[ée]ro (?:de |d['’])(?:\\p{Lu}|(?:mon|ma|mes) |maman\\b|papa\\b|mamie\\b|papy\\b)")

    /** What the phone would have to read for [q], or null. */
    fun phone(q: String): PhoneSource? {
        val t = ask(q)?.takeIf { !explain.containsMatchIn(it) || ofSomeone.containsMatchIn(q) } ?: return null
        return when {
            notifications.containsMatchIn(t) -> PhoneSource.NOTIFICATIONS
            messages.containsMatchIn(t) -> PhoneSource.SMS
            calendar.containsMatchIn(t) -> PhoneSource.CALENDAR
            contact.containsMatchIn(t) || ofSomeone.containsMatchIn(q) -> PhoneSource.CONTACTS
            else -> null
        }
    }

    // ---- Files

    private const val EXT = "txt|csv|json|md|xlsx?|docx?|pdf|py|js|html|xml"
    private const val DO = "cree[rz]?|creer|fai[st]|faire|genere[rz]?|ecri[st]|ecrire|redige[rz]?|prepare[rz]?|donne[rz]?|exporte[rz]?|enregistre[rz]?|sauvegarde[rz]?|converti[rst]?|convertir|mets?|met|mettre|veux|voudrais|besoin|" +
        "make|create|generate|write|draft|prepare|give|export|save|convert|want|need|put|turn|erstelle|schreibe?|mach|gib|speichere|exportiere|crea|genera|escribe|haz|dame|guarda|exporta|quiero"
    private val file = Regex(
        "\\b(?:$DO)\\b.{0,60}(?:\\bfichiers?\\b|\\bfiles?\\b|\\bdatei\\b|\\barchivo\\b|\\.(?:$EXT)\\b|\\b(?:pdf|csv|xlsx?|docx?|excel|tableur|spreadsheet)\\b|\\b(?:en|in|to|as|sous|document|fichier|file|format|auf) word\\b|\\bword (?:document|file|doc)\\b|\\bhoja de c|\\btelecharge(?:r|able)\\b|\\bdownload)|" +
            "^(?:exporte|export|telecharge|download|exportiere|exporta|descarga)[rz]?\\b.{0,30}\\b(?:ca|cela|ce|cette|le|la|it|this|that|en|as|to|das|als|esto|como)\\b|^(?:un |le |a |the )?(?:fichier|file|tableur|spreadsheet|(?:tableau|document) (?:excel|word|pdf|csv))\\b.{0,60}$",
    )
    private val document = Regex(
        "\\b(?:cree[rz]?|creer|fai[st]|faire|genere[rz]?|ecri[st]|ecrire|redige[rz]?|prepare[rz]?|make|create|generate|write|draft|prepare|erstelle|schreibe?|crea|genera|escribe)(?:[- ](?:moi|me|mir))?\\s+" +
            "(?:(?:un|une|le|la|mon|ma|a|an|the|my|ein|eine|einen|una|mi)\\s+)(?:(?!mot|word|phrase|sentence|avec|with|de|of|summary|resume)[\\p{L}-]+\\s+){0,2}" +
            "(?:cv|lettre|letter|rapport|report|document|facture|invoice|contrat|contract|devis|bericht|informe|carta|curriculum)\\b(?! (?:entre|between|avec|with|de force))|\\b(?:write|make|create|draft|prepare)\\b.{0,8}\\b(?:my|a) resume\\b|\\b(?:schreibe?|erstelle)\\b.{0,8}\\b(?:einen|den) brief\\b",
    )
    private val readFile = Regex("^(?:peux[- ]tu |tu peux |can you |please )?(?:me |m')?(?:resume[rz]?|lis|lire|analyse[rz]?|explique[rz]?|corrige[rz]?|tradui\\w*|summari[sz]e|read|explain|analy[sz]e|translate)\\b")

    /** The person wants a file to keep, not an explanation about files. */
    fun file(q: String): Boolean {
        val t = WebWords.fold(q).replace('’', '\'').trim().let { if (it.length <= 700) it else it.take(350) + " \n " + it.takeLast(250) }
        return !explain.containsMatchIn(t) && !readFile.containsMatchIn(t) && (file.containsMatchIn(t) || document.containsMatchIn(t))
    }
}
