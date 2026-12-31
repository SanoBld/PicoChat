package com.picochat.app.domain

import com.picochat.app.core.L
import com.picochat.app.core.PlatformCaps
import com.picochat.app.core.tx
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Pref
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr

/**
 * A setting the chat knows about: where it is, and how to switch it when that is safe.
 *
 * [words] is what people call it, in English, French, Spanish and German, read on text without accents (see
 * [SettingsCommands]). [place] is its page, then its sub-tab when the page has some ("chat#talk"). A setting without [set] is only shown: it needs a
 * choice, a permission or a confirmation that only its page asks for.
 */
internal class AppSetting(
    val id: String,
    place: String,
    val title: () -> String,
    words: String,
    val get: (() -> Boolean)? = null,
    val set: ((Boolean) -> Unit)? = null,
    /** What [set] writes: their values are kept to undo a change. */
    val prefs: List<Pref<*>> = emptyList(),
    /** True when nothing is left to do to have it on (or off). */
    isDone: ((Boolean) -> Boolean)? = null,
    val available: () -> Boolean = { true },
) {
    val words = Regex("\\b(?:$words)\\b")
    val done: (Boolean) -> Boolean = isDone ?: { wanted -> get?.invoke() == wanted }

    /** What SettingsPages.open takes. */
    val page = place.substringBefore('#')
    val tab = place.substringAfter('#', "").ifEmpty { null }
}

internal object AppSettings {
    private fun mobile() = PlatformCaps.name == "android" || PlatformCaps.name == "ios"

    private fun switch(
        id: String, page: String, title: () -> String, words: String, pref: BoolPref, available: () -> Boolean = { true },
    ) = AppSetting(id, page, title, words, { pref.value }, { pref.set(it) }, listOf(pref), available = available)

    private fun place(id: String, page: String, title: () -> String, words: String, available: () -> Boolean = { true }) =
        AppSetting(id, page, title, words, available = available)

    /** The first one that matches wins: the precise names come before the general ones. */
    val all: List<AppSetting> by lazy {
        listOf(
            // ---- Switches
            switch("webAsk", "chat#talk", { tr("cs_web_ask") },
                "(?:demander? (?:avant|la permission)(?: d'| de )?(?:utiliser |aller sur )?(?:l')?(?:internet|web)|(?:demande|confirmation) (?:avant|pour) (?:l')?(?:internet|le web)|ask(?:ing)? before (?:using )?(?:the )?(?:internet|web))",
                Prefs.webAsk),
            AppSetting(
                "web", "context", { tr("set_item_web") },
                "(?:recherches? (?:sur (?:le |l')?)?(?:web|internet|en ligne)|(?:acces|connexion) (?:a )?(?:l')?internet|internet|web ?search(?:es|ing)?|search(?:ing)? (?:the )?(?:web|internet)|busqueda(?: en)?(?: la)? (?:web|internet)|(?:web|internet)[- ]?suche)",
                { Prefs.webSearch.value || Prefs.webAuto.value },
                { on ->
                    Prefs.webSearch.set(on)
                    if (!on) Prefs.webAuto.set(false)
                },
                listOf(Prefs.webSearch, Prefs.webAuto),
            ),
            switch("sayActions", "chat#talk", { tr("set_ai_say") },
                "(?:(?:dire|annonces?|confirmations?)(?: (?:de )?ce que tu (?:fais|changes|as (?:fait|change)))?|(?:dis|dire)(?:[- ]moi)? ce que tu (?:fais|changes)|annonces? (?:de tes|des) (?:actions|changements)|(?:announce|confirm|tell me)(?: what you (?:do|change))|action messages|ce que tu (?:fais|changes|modifies|as (?:fait|change|modifie))|what you (?:do|change|did|changed))",
                Prefs.sayActions),
            switch("followUps", "chat#answers", { tr("opt_follow_ups") },
                "(?:questions? (?:proposees?|suggerees?|de suivi)|suggestions?(?: de questions?)?|proposer des questions|follow[- ]?ups?(?: questions?)?|suggested questions?|preguntas sugeridas|folgefragen)",
                Prefs.followUps),
            switch("memory", "memory", { tr("memory_title") },
                "(?:memoire(?: de (?:l'ia|pico))?|souvenirs|memory|memoria|gedachtnis)",
                Prefs.memoryEnabled),
            switch("contextTime", "context", { tr("ctx_time") },
                "(?:date et (?:l')?heure|heure et (?:la )?date|fuseau horaire|date and time|time zone|fecha y hora|datum und uhrzeit)",
                Prefs.contextTime),
            switch("autoTitle", "chat#talk", { tr("cs_auto_title") },
                "(?:titres? automatiques?|auto(?:matic)?[- ]?titles?|titulos automaticos|automatische titel)",
                Prefs.autoTitle),
            switch("sendOnEnter", "chat#talk", { tr("cs_enter") },
                "(?:(?:envoi|envoyer)(?: avec| par)? (?:la touche )?entree|entree (?:pour )?envo(?:ie|yer)|send (?:on|with) enter|enter (?:to )?sends?|enviar con (?:enter|intro)|senden mit (?:enter|eingabe))",
                Prefs.sendOnEnter),
            switch("stream", "chat#talk", { tr("cs_stream") },
                "(?:reponses? en direct|affichage (?:progressif|en direct)|live (?:answers|responses)|streaming|respuestas en directo|live[- ]antworten)",
                Prefs.streamResponses),
            switch("dev", "chat#advanced", { tr("cs_dev") },
                "(?:infos? (?:avancees?|techniques?)|advanced (?:info(?:rmation)?|details)|mode (?:detaille|developpeur)|developer mode|dev mode|modo (?:desarrollador|detallado)|entwicklermodus)",
                Prefs.devMode),
            switch("autoSpeak", "chat#talk", { tr("tools_auto_speak") },
                "(?:lecture (?:automatique|a voix haute)(?: des reponses)?|lire les reponses(?: a voix haute)?|read (?:answers )?aloud|auto[- ]?speak|leer (?:las )?respuestas|(?:antworten )?vorlesen)",
                Prefs.autoSpeak),
            // Pure black only shows with the dark theme: asking for it turns that on too.
            AppSetting(
                "oled", "appearance#colors", { L.apOledTitle },
                "(?:(?:(?:theme|mode|fond|ecran|affichage) )?(?:(?:noir|sombre) )?(?:(?:pur|profond|absolu) )?(?:oled|amoled)(?: (?:black|dark|noir))?(?: (?:theme|mode|background))?|" +
                    "(?:theme|mode|fond|ecran|affichage) noir(?: (?:pur|profond|absolu))?|noir (?:pur|profond|absolu)|" +
                    "(?:(?:pure|true|oled|amoled) )?black (?:(?:oled|amoled) )?(?:theme|mode|background)|pure black|" +
                    "(?:tema |fondo )?negro (?:puro|oled)|tema negro|(?:reines )?schwarz(?:es)? (?:design|theme)|reines schwarz)",
                { Prefs.pureBlack.value && Prefs.themeMode.value == "dark" },
                { on ->
                    Prefs.pureBlack.set(on)
                    if (on) Prefs.themeMode.set("dark")
                },
                listOf(Prefs.pureBlack, Prefs.themeMode),
                isDone = { on -> if (on) Prefs.pureBlack.value && Prefs.themeMode.value == "dark" else !Prefs.pureBlack.value },
            ),
            switch("haptic", "appearance#interface", { L.onboardHapticTitle },
                "(?:vibrations?|retour haptique|haptique|haptics?|haptic feedback|vibracion(?:es)?|haptik)",
                Prefs.hapticFeedback, ::mobile),
            switch("motionBlur", "appearance#interface", { tx("set_mblur_t") },
                "(?:flou(?: de mouvement| d'animation)?|motion blur|desenfoque|bewegungsunscharfe)",
                Prefs.motionBlur),
            switch("navLabels", "appearance#interface", { L.apShowTabLabels },
                "(?:noms? (?:des|sous les) (?:onglets|icones)|libelles? des onglets|tab labels?|nombres de las pestanas|tab[- ]?beschriftungen)",
                Prefs.navLabels),
            AppSetting(
                "notifications", "notifications", { tr("n_title") },
                "(?:notifications?|notifs?|notificaciones|benachrichtigungen)",
                { Prefs.notifAnswers.value || Prefs.notifDone.value },
                { on ->
                    Prefs.notifAnswers.set(on)
                    Prefs.notifDone.set(on)
                },
                listOf(Prefs.notifAnswers, Prefs.notifDone),
            ),
            switch("eco", "battery#triggers", { tx("ui_battery_saver") },
                "(?:economie(?: d'energie| de batterie)|economiseur(?: de batterie| d'energie)?|battery saver|power saving|ahorro de (?:bateria|energia)|energiesparmodus|stromsparmodus)",
                Prefs.ecoMode, ::mobile),
            // ---- Only shown: they open a choice, a permission or a confirmation
            place("theme", "appearance#colors", { L.settingsTheme }, "(?:themes?|mode (?:sombre|nuit|clair|jour)|(?:dark|light|night) mode|modo (?:oscuro|claro)|dunkelmodus|hellmodus)"),
            place("accent", "appearance#colors", { L.settingsAccentColor }, "(?:couleurs?(?: d'accent| principale| de l'app(?:li)?)?|accent colou?r|colou?rs?|color(?:es)?|farben?)"),
            place("font", "appearance#text", { tx("txt_font") }, "(?:polices?(?: d'ecriture)?|typographie|(?:taille|grosseur) (?:du |des )?(?:textes?|caracteres|ecriture)|fonts?(?: size)?|text size|tipo de letra|fuente|schrift(?:art|grosse)?)"),
            place("language", "language", { L.settingsLanguage }, "(?:langues?|languages?|idioma|sprache)"),
            place("navigation", "appearance#interface", { L.apNavBarSection }, "(?:barre (?:de navigation|d'onglets|des onglets|laterale)|navigation bar|tab bar|barra de navegacion|navigationsleiste)"),
            place("panels", "appearance#interface", { tr("panel_list") }, "(?:(?:reduire|largeur de|collapse) (?:la |the )?)?(?:listes? (?:des|de) (?:discussions|conversations|chats)|panneaux?|menu lateral|side ?bar|side menu|chat list|lista de chats|menu lateral|seitenleiste|chatliste)"),
            place("apikeys", "cloud#accounts", { tr("cloud_title") }, "(?:cles? api|api keys?|ia (?:dans le |en )?cloud|(?:le )?cloud|claves? api|api[- ]schlussel)"),
            place("sync", "sync#devices", { tr("sync_title") }, "(?:synchro(?:nisation)?|sync|sincronizacion|synchronisierung)"),
            place("backup", "backup", { tr("bk_title") }, "(?:sauvegardes?|(?:exporter|importer)(?: mes (?:donnees|discussions|conversations))?|backups?|copia de seguridad|sicherung)"),
            place("storage", "storage#contents", { tr("set_storage") }, "(?:stockage|espace (?:disque|utilise)|(?:supprime[rsz]?|efface[rsz]?) (?:toutes? )?(?:mes|les) (?:donnees|discussions|conversations)|reinitialis\\w*|storage|almacenamiento|speicher(?:platz)?)"),
            place("privacy", "privacy", { tr("set_privacy") }, "(?:confidentialite|vie privee|privacy|privacidad|datenschutz)"),
            place("location", "context", { tr("ctx_location") }, "(?:localisation|geolocalisation|position|location|ubicacion|standort)"),
            place("engine", "context", { tr("engine_title") }, "(?:moteur de recherche|search engine|motor de busqueda|suchmaschine|duckduckgo|mojeek)"),
            place("voice", "context", { tr("voice_section") }, "(?:(?:reconnaissance|modele de|la )?voix|voice(?: recognition)?|voz|stimme|whisper)"),
            place("instructions", "chat#talk", { tr("cs_system_prompt") }, "(?:(?:prompt|instructions?) (?:systeme|personnalisees?)|system prompt|custom instructions)"),
            place("name", "chat#talk", { tr("ap_name") }, "(?:mon prenom|my name|mi nombre|mein name)"),
            place("temperature", "chat#answers", { tr("cs_temperature") }, "(?:temperature|creativite|style (?:d'ecriture|de reponse)|writing style)"),
            place("reasoning", "chat#answers", { tr("opt_reasoning") }, "(?:reflexion|raisonnement|reasoning|thinking|razonamiento|nachdenken)"),
            place("length", "chat#answers", { tr("answer_len") }, "(?:(?:longueur|taille) des reponses|answer length|longitud de las respuestas|antwortlange)"),
            place("hf", "hf", { tr("set_hf") }, "(?:hugging ?face|jeton hf|hf token)"),
            place("background", "background", { tr("bg_title") }, "(?:arriere[- ]plan|background|segundo plano|hintergrund)"),
            place("startup", "startup", { L.settingsStartupPage }, "(?:(?:page|onglet|ecran) (?:de demarrage|d'ouverture|au lancement)|startup (?:page|tab)|pantalla de inicio|startseite)"),
            place("assistant", "assistant#assistant", { tr("set_assistant") }, "(?:assistant(?: android| vocal| du telephone)?|assistent|asistente)") { PlatformCaps.name == "android" },
            place("access", "access", { tr("acc_title") }, "(?:acces (?:aux? |a (?:mes|l'))?(?:contacts|sms|agenda|calendrier)|contacts|sms|agenda|calendrier)") { PlatformCaps.name == "android" },
            place("updates", "updates", { tr("upd_title") }, "(?:mises? a jour|updates?|actualizaciones|aktualisierungen)"),
            place("commands", "chat#talk", { tr("ctx_auto_cmd") }, "(?:changer les reglages|commandes automatiques|actions automatiques)"),
        )
    }

    /** Null for a setting this version or this device does not have. */
    fun find(id: String): AppSetting? = all.firstOrNull { it.id == id && it.available() }
}
