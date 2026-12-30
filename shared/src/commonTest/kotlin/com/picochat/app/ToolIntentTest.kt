package com.picochat.app

import com.picochat.app.domain.Calculator
import com.picochat.app.domain.CardService
import com.picochat.app.domain.CorePrompt
import com.picochat.app.domain.FileOutput
import com.picochat.app.domain.MapService
import com.picochat.app.platform.PhoneSource
import com.picochat.app.domain.ToolIntent
import com.picochat.app.domain.WebIntent
import com.picochat.app.data.model.AppJson
import kotlin.test.Test
import kotlin.test.assertEquals

/** Ordinary sentences must not start a tool, and real requests must. Every failure is listed at once. */
class ToolIntentTest {
    private fun <T> check(expected: T, vararg said: String, of: (String) -> T) =
        assertEquals("", said.filter { of(it) != expected }.joinToString(" ## ") { "$it -> ${of(it)}" })

    private val scoreboard = AppJson.parseToJsonElement(
        """{"events":[${listOf("Calgary Flames" to "San Jose Sharks", "Utah Mammoth" to "New Jersey Devils", "Paris Saint-Germain" to "Nice", "Los Angeles Lakers" to "Boston Celtics").joinToString(",") { (h, a) ->
            """{"competitions":[{"competitors":[{"homeAway":"home","score":"5","team":{"displayName":"$h","abbreviation":"${if (h.startsWith("Paris")) "PSG" else "HHH"}"}},{"homeAway":"away","score":"1","team":{"displayName":"$a","abbreviation":"AAA"}}]}],"status":{"type":{"state":"post"}}}"""
        }}]}""",
    )
    private fun scores(q: String) = if (ToolIntent.score(q)) CardService.parseScoreboard(scoreboard, "x", ToolIntent.teams(q)).size else 0

    @Test
    fun resultsOfOtherThingsAreNotMatches() {
        check(
            0, "Mes parents peuvent-ils quand même voir mes résultats scolaires ?", "Quand sortent les résultats du bac à Paris ?", "Explique-moi mes résultats d'analyse de sang",
            "J'ai gagné du temps aujourd'hui", "comment interpréter ces résultats", "I won a nice prize", "What a nice result", "Do these colours match my new shirt?", "un spiel pour des enfants",
            "qui a gagné la guerre de cent ans ?", "résultats des élections à Paris", "score de crédit à Boston", "écris une histoire où Paris gagne le match", "qui a gagné la finale 2006 Paris Nice ?",
            "le résultat de mon entretien à Paris", "Ich möchte ein Spiel spielen", "comment améliorer mon score au test", "mes nouveaux résultats sont meilleurs que ceux de mes amis",
            "Wie sind meine Schulergebnisse?", "¿Mis padres pueden ver mis resultados escolares?", "Can my parents see my test results?",
        ) { scores(it) }
        check(
            1, "score du PSG", "résultat PSG Nice", "qui a gagné hier, Lakers ou Celtics ?", "résultat du match de Paris hier", "Did the Lakers win last night?", "score de nice", "le PSG a gagné ?", "Ergebnis Lakers gegen Celtics", "score flames",
            "résultat du PSG", "resultado del partido Lakers Celtics",
        ) { scores(it) }
    }

    @Test
    fun timeIsNotTheWeather() {
        check(
            false, "à quel temps est conjugué ce verbe ?", "Quel temps me faut-il pour courir 10 km ?", "ce qu'il fait dans la vie", "le temps qu'il me reste", "prévisions de ventes pour 2027", "c'est quoi une météorite ?",
            "comment fonctionne la météo ?", "crée une application météo", "I feel under the weather", "clima laboral en una empresa", "traduis : quel temps fait-il à Paris ?", "Mon chat ne sait pas ce qu'il fait", "sales forecast for Q3",
        ) { ToolIntent.weather(it) }
        check(
            true, "quel temps fait-il à Paris ?", "météo Lyon", "Quel temps fera-t-il demain ?", "what's the weather in London?", "How is the weather today?", "Wie wird das Wetter morgen in Berlin?", "¿Qué tiempo hace en Madrid?",
            "donne-moi la météo", "il va pleuvoir demain à Lille ?", "quel temps à Nice", "Comment sera la météo demain ?",
        ) { ToolIntent.weather(it) }
        val cities = mapOf(
            "météo Paris" to "Paris", "quel temps fait-il à Lyon demain ?" to "Lyon", "la météo de demain à Lille" to "Lille", "météo pour ce week-end à Aix en Provence" to "Aix", "météo de la semaine" to null, "météo en ce moment" to null,
            "météo à La Rochelle" to "La Rochelle", "weather in New York tomorrow" to "New York", "météo aujourd'hui" to null, "weather for my trip" to null, "Wetter in Berlin morgen" to "Berlin", "tiempo que hace en Madrid hoy" to "Madrid",
            "tu peux me donner la météo à Nice stp" to "Nice", "météo pour demain" to null, "quel temps fait-il au Mans ?" to "Mans",
        )
        assertEquals("", cities.filter { ToolIntent.city(it.key) != it.value }.map { "${it.key} -> ${ToolIntent.city(it.key)}" }.joinToString(" ## "))
    }

    @Test
    fun figuresOfSpeechAreNotRoutes() {
        check(
            false, "comment aller mieux ?", "How to get to sleep faster?", "how can I go from junior to senior developer?", "comment aller à l'essentiel dans un texte ?", "How do I get my ex to talk to me?", "la direction de l'entreprise à Paris",
            "la route de la soie", "le trajet de la lumière du Soleil à la Terre", "où on est né compte-t-il ?", "où je suis allé hier", "ma position sur le nucléaire", "how do I get better at chess?", "comment aller au bout de ses rêves ?",
            "how do I navigate to settings?", "où en est le projet ?", "Who is the director of the film?", "corrige : comment aller à Paris ?",
        ) { MapService.needsNetwork(it) }
        check(
            true, "itinéraire de Paris à Lyon", "comment aller à Marseille ?", "how do I get to London?", "où suis-je ?", "tu sais où je suis ?", "directions to Central Park", "trajet Paris vers Lille à pied", "comment aller au Louvre ?",
            "how to get from Boston to New York", "Wie komme ich nach Berlin?", "¿Cómo llego a Madrid?", "montre ma position", "trace un itinéraire vers la gare", "crée un itinéraire de Nice à Cannes",
        ) { MapService.needsNetwork(it) }
        check(false, "ma carte bancaire est bloquée", "quelle carte graphique choisir", "une carte de visite", "quelle marque de voiture choisir ?", "how to use map in Kotlin", "affiche une carte d'identité") { MapService.mapIntent(it) }
        check(true, "montre Paris sur la carte", "ajoute un point sur la tour Eiffel", "show Rome on the map", "affiche une carte de Lyon") { MapService.mapIntent(it) }
    }

    @Test
    fun thePhoneIsNotReadForNothing() {
        check(
            null, "comment désactiver les notifications ?", "numéro de sécurité sociale", "termine ce texte", "les événements de mai 1968", "lentilles de contact", "écris un SMS d'anniversaire pour Paul", "c'est quoi un SMS ?",
            "fais un planning de révision", "How do push notifications work?", "comment préparer une réunion demain ?", "c'est quoi un agenda politique", "le numéro de série de mon PC", "un message de paix",
        ) { ToolIntent.phone(it) }
        check(PhoneSource.CONTACTS, "numéro de Marie", "c'est quoi le numéro de Paul ?", "What's Anna's phone number?", "le téléphone de Léa", "cherche dans mes contacts") { ToolIntent.phone(it) }
        check(PhoneSource.CALENDAR, "j'ai quoi dans mon agenda ?", "ai-je un rendez-vous demain ?", "What meetings do I have today?", "c'est quand mon prochain rdv ?", "Quels sont mes rendez-vous cette semaine ?") { ToolIntent.phone(it) }
        check(PhoneSource.SMS, "Quels sont mes derniers messages ?", "lis mes sms", "j'ai reçu un message ?", "read my latest texts messages") { ToolIntent.phone(it) }
        check(PhoneSource.NOTIFICATIONS, "résume mes notifications", "any new notifications?", "quelles sont les dernières notifications ?") { ToolIntent.phone(it) }
    }

    @Test
    fun talkingAboutFilesDoesNotMakeOne() {
        check(
            false, "comment télécharger une vidéo ?", "les exportations de la France", "qu'est-ce qu'un fichier ?", "fais un résumé de ce texte", "qu'est-ce que je fais avec ce document ?", "write a brief summary", "write a word with the letter A",
            "résume ce pdf", "comment faire une somme dans Excel ?", "Mach mir eine Tabelle", "How do I open a PDF file?", "Explique le rapport entre A et B", "je fais le rapport entre les deux", "le téléchargement est lent",
        ) { FileOutput.requested(it) }
        check(
            true, "fais-moi un tableau de budget en Excel", "écris une lettre de motivation", "fais un CV", "crée un fichier csv des pays", "Write me a cover letter", "export it to csv", "make a resume", "exporte ça en pdf", "Schreibe einen Brief an Anna",
            "mets ça dans un fichier", "tu peux me faire un rapport sur les volcans", "un fichier excel des saisons", "génère notes.md", "peux-tu créer un document Word sur Rome ?",
        ) { FileOutput.requested(it) }
    }

    @Test
    fun datesAndFormatsAreNotSums() {
        check(
            null, "C'est quoi le 24/7 ?", "que s'est-il passé le 11/09 ?", "la saison 2024-2025 est finie ?", "c'est quoi le format 16/9 ?", "on a gagné 3-0 hier ?", "un écran 1920x1080 est bien ?", "what is 9/11?", "combien de jours depuis le 2024-11-09 ?",
            "c'est quoi un 4x4 ?", "Mon numéro est 06-12-34 ?", "What does 24/7 mean?",
        ) { Calculator.find(it)?.card?.get("result")?.toString() }
        check("\"5\"", "10/2", "c'est quoi 10/2", "combien fait 10/2 ?", "10 / 2 ?", "calcule 10/2 stp", "3+2", "what is 10/2?", "7-2", "5x1 ?", "5 x 1", "10 divisé par 2") { Calculator.find(it)?.card?.get("result")?.toString() }
    }

    @Test
    fun ownLifeIsNotSearched() {
        check(
            false, "mon travail actuel ne me plaît pas", "Mes parents peuvent-ils quand même voir mes résultats scolaires ?", "je suis ouvert d'esprit", "à quel temps est conjugué ce verbe ?", "les résultats de mon examen me stressent",
            "my current job is boring", "les scores de mes élèves sont bas",
        ) { WebIntent.needsWeb(it) }
        check(true, "score du PSG hier", "les horaires de la poste", "le magasin est ouvert dimanche ?", "quel est le prix de mon iPhone 15 d'occasion ?", "quel temps fait-il à Lyon ?") { WebIntent.needsWeb(it) }
    }

    @Test
    fun notesFollowTheQuestion() {
        fun note(q: String) = CorePrompt.turnNote(q, small = true, wantsFile = false, hasResults = false)
        check(false, "Est-ce que mes parents peuvent voir mes notes ?", "que faire un jour de pluie ?", "analyse mes données", "do these colours match?") { "Today is" in note(it) || "Facts about Pico" in note(it) || "recent news" in note(it) }
        check(false, "J'ai eu 14 en maths et 11 en anglais, c'est bien ?") { "Calculate" in note(it) }
        check(true, "J'ai 12 billes et j'en perds 5, combien il en reste ?") { "Calculate" in note(it) }
        check(true, "quel jour on est ?", "combien de jours avant Noël ?", "¿qué día es hoy?", "où vont mes données ?") { "Today is" in note(it) || "Facts about Pico" in note(it) }
    }

    @Test
    fun aSchoolSubjectIsNotATranslation() {
        check(false, "Et en anglais, j'ai eu combien ?", "ma moyenne en anglais", "je suis nul en allemand", "What grade did I get in French?") { CorePrompt.isTranslation(it) }
        check(true, "traduis en anglais : j'ai faim", "comment dit-on chat en anglais ?", "bonjour en espagnol", "en anglais", "how do you say cat in French?", "traduis mes notes en anglais") { CorePrompt.isTranslation(it) }
    }

    @Test
    fun somethingToRememberStandsAlone() {
        check(true, "Retiens que je passe le bac en juin", "remember that I like tea") { WebIntent.standsAlone(it) }
        check(false, "tu te souviens de mon bac ?", "retiens-le") { WebIntent.standsAlone(it) }
    }
}
