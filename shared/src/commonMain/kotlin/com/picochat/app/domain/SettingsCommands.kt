package com.picochat.app.domain

import com.picochat.app.data.model.ChatMessage
import com.picochat.app.data.model.ChatRole
import com.picochat.app.data.store.BoolPref
import com.picochat.app.data.store.Pref
import com.picochat.app.data.store.StringPref
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr
import com.picochat.app.util.text
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * "Where is the dark mode?", "turn off the web search": answered by the app, not by the model, which knows neither the
 * settings nor how to change them. Only what the person wrote is read: never an answer, a file or a web page.
 *
 * A part of a message counts only when nothing is left of it once the action, the setting and the small words are taken
 * out: "turn off the notifications of my Samsung phone" is a question for the model.
 */
internal object SettingsCommands {
    /** The card that shows a setting under an answer. */
    const val CARD = "setting"

    private const val MAX_LENGTH = 200

    enum class Action { ON, OFF, SHOW }

    class Request(val action: Action, val setting: AppSetting)

    /** [rest] is true when the message asks something else too. */
    class Parsed(val requests: List<Request>, val rest: Boolean)

    class Result(val text: String, val cards: List<JsonObject>, val changes: String, val rest: Boolean)

    private val clauses = Regex("[.!?;,\\n]+| (?:et|puis|and|then|y|und|ainsi que) ")

    private val where = Regex(
        "^(?:(?:ou|where|donde|wo) (?:est|sont|se trouvent?|puis[- ]je|je (?:peux|dois|trouve)|trouver|on|is|are|can i|do i|esta|estan|puedo|ist|sind|kann ich|finde ich)\\b|" +
            "(?:ou|where|donde|wo)\\b|(?:comment|how (?:do i|can i|to)|como(?: puedo)?|wie(?: kann ich)?)\\b)",
    )
    private val off = Regex(
        "\\b(?:ne (?:me )?(?:dis|dites|annonce[sz]?|confirme[sz]?) (?:plus|pas)|(?:do not|don't|stop) (?=tell|announc|confirm)|desactiv\\w*|enlev\\w*|coup(?:e|es|er|ez)|retir\\w*|supprim\\w*|etein\\w*|arret\\w*|turn(?:ed)? off|switch off|disable|stop|remove|" +
            "desactiva\\w*|quita\\w*|apaga\\w*|deaktivier\\w*|ausschalten|schalte? aus)\\b",
    )
    private val on = Regex(
        "\\b(?:dis[- ]moi (?=ce que)|(?=tell me what)|activ(?:e|es|er|ez)|reactiv\\w*|allum\\w*|remet(?:s|tre|tez)?|met(?:s|tre|tez)?|turn(?:ed)? on|switch on|enable|activa\\w*|enciende|" +
            "aktivier\\w*|einschalten|schalte? ein)\\b",
    )
    private val change = Regex("\\b(?:chang\\w*|modifi\\w*|regl(?:e|es|er|ez)|choisi\\w*|trouv\\w*|change|set|find|choose|cambi\\w*|ander\\w*|wechsel\\w*)\\b")

    /** Words that change nothing: what is left after them must be empty. */
    private val filler = (
        "le la les l un une des de du d a au aux en mon ma mes ce cet cette ces ca truc trucs chose option options fonction fonctionnalite reglage reglages " +
            "parametre parametres mode bouton dans sur app appli application picochat pico moi me m te tu vous je j il on qui que qu est ce pour peux peut " +
            "pourrais pouvez voudrais veux aimerais faut faudrait dois ne plus stp svp s plait merci salut bonjour ok oui non alors aussi maintenant direct " +
            "the an of in to my your this that it setting settings feature please can could you i want would like do does is are now thanks " +
            "el los las un una mi este esta ajuste ajustes opcion funcion por favor puedes puedo quiero " +
            "der die das den dem ein eine mein meine bitte kannst du ich einstellung funktion"
        ).split(' ').toSet()

    private val words = Regex("[a-z0-9']+")

    fun parse(text: String): Parsed {
        val none = Parsed(emptyList(), true)
        if (text.length > MAX_LENGTH || "```" in text) return none
        val requests = mutableListOf<Request>()
        var rest = false
        var last: Action? = null
        for (part in WebWords.fold(text).replace('’', '\'').split(clauses)) {
            val clause = part.trim()
            if (words.findAll(clause).all { small(it.value) }) continue
            val request = read(clause, last)
            if (request == null) {
                rest = true
            } else {
                requests += request
                last = request.action
            }
        }
        return Parsed(requests.distinctBy { it.setting.id }, rest)
    }

    private fun small(word: String) = word.split('\'').all { it.isEmpty() || it in filler }

    /** [last]: "turn off the notifications and the vibration" says the action once. */
    private fun read(clause: String, last: Action?): Request? {
        val asked = where.containsMatchIn(clause)
        val action = when {
            asked -> Action.SHOW
            // "active le truc pour enlever la recherche": what it removes is what counts.
            off.containsMatchIn(clause) -> Action.OFF
            on.containsMatchIn(clause) -> Action.ON
            change.containsMatchIn(clause) -> Action.SHOW
            else -> last
        } ?: return null
        var bare = clause.replace(where, " ").replace(off, " ").replace(on, " ").replace(change, " ")
        // Looked up in the whole clause first: "envoyer avec entrée" holds no verb to remove.
        val setting = AppSettings.all.firstOrNull { it.available() && (it.words.containsMatchIn(bare) || it.words.containsMatchIn(clause)) } ?: return null
        bare = if (setting.words.containsMatchIn(bare)) bare.replace(setting.words, " ") else
            clause.replace(setting.words, " ").replace(where, " ").replace(off, " ").replace(on, " ").replace(change, " ")
        if (!words.findAll(bare).all { small(it.value) }) return null
        return Request(action, setting)
    }

    /**
     * The setting a message wants switched when [parse] did not understand it well enough to act: the model answers,
     * and must not say the change was made (see [claimsChange]).
     */
    fun nearMiss(text: String): AppSetting? {
        if (text.length > MAX_LENGTH || "```" in text) return null
        for (part in WebWords.fold(text).replace('’', '\'').split(clauses)) {
            val clause = part.trim()
            if (where.containsMatchIn(clause) || !(off.containsMatchIn(clause) || on.containsMatchIn(clause)) || read(clause, null) != null) continue
            AppSettings.all.firstOrNull { it.available() && it.words.containsMatchIn(clause) }?.let { return it }
        }
        return null
    }

    private val claim = Regex(
        "\\bj'ai (?:bien |maintenant )?(?:active|desactive|change|modifie|regle|mis|coupe|enleve|allume|eteint)\\b|\\bc'est fait\\b|" +
            "\\b(?:est|a ete) (?:desormais |maintenant |bien )?(?:activee?|desactivee?)\\b|" +
            "\\bi(?:'ve| have)? (?:now )?(?:turned|switched|enabled|disabled|activated|deactivated|changed)\\b|" +
            "\\b(?:is|has been) (?:now )?(?:enabled|disabled|activated|deactivated|turned o(?:n|ff))\\b|" +
            "\\bhe (?:activado|desactivado|cambiado)\\b|\\bich habe\\b[^.!?]{0,60}\\b(?:aktiviert|deaktiviert|geandert)\\b|\\berledigt\\b|" +
            // "Thème noir OLED activé.": a short first sentence that only announces it.
            "^[^.!?\\n]{0,60}\\b(?:activee?|desactivee?|enabled|disabled|activated|activado|desactivado|aktiviert|deaktiviert)\\s*(?:[.!]|$)",
    )

    /** True when [answer] says something was switched or changed. */
    fun claimsChange(answer: String): Boolean = claim.containsMatchIn(WebWords.fold(answer).replace('’', '\'').trim().trimStart('*', ' '))

    /** Said instead of a false "done", with the card of the setting. */
    fun notDone(setting: AppSetting): Pair<String, JsonObject> = tr("set_ai_not_done", mapOf("name" to setting.title())) to card(setting.id)

    /**
     * Does what [text] asks about the settings, null when it asks nothing about them. A change is only made when the
     * person lets the chat make changes; otherwise the card shows the switch.
     */
    fun run(text: String, previous: List<ChatMessage> = emptyList(), replaced: ChatMessage? = null): Result? {
        val folded = WebWords.fold(text).replace('’', '\'').trim()
        if (undo.matches(folded)) return undo(previous)
        if (whatChanged.matches(folded)) return whatChanged(previous)
        val parsed = parse(text)
        if (parsed.requests.isEmpty()) return null
        val lines = mutableListOf<String>()
        val changes = mutableListOf<String>()
        val cards = parsed.requests.map { r ->
            val s = r.setting
            val args = mapOf("name" to s.title())
            val wanted = r.action == Action.ON
            val set = s.set
            var was: JsonObject? = replaced?.cards?.firstOrNull { it.cardType == CARD && it["id"].text() == s.id }?.get("was") as? JsonObject
            lines += when {
                r.action == Action.SHOW -> tr("set_ai_where", args)
                set == null -> tr("set_ai_yourself", args)
                !Prefs.autoCommands.value -> tr("set_ai_locked", args)
                s.done(wanted) -> tr(if (wanted) "set_ai_already_on" else "set_ai_already_off", args)
                else -> {
                    was = JsonObject(s.prefs.associate { it.key to saved(it) })
                    val theme = Prefs.themeMode.value
                    set(wanted)
                    var said = tr(if (wanted) "set_ai_on" else "set_ai_off", args)
                    if (theme != Prefs.themeMode.value) said += " " + tr("set_ai_dark_too")
                    said.also { changes += it }
                }
            }
            buildJsonObject {
                put("type", CARD)
                put("id", s.id)
                was?.let { put("was", it) }
            }
        }
        // Silent: the card alone shows the change. Questions are still answered.
        val silent = !Prefs.sayActions.value && parsed.requests.all { it.action != Action.SHOW && it.setting.set != null } && Prefs.autoCommands.value
        return Result(if (silent) "" else lines.joinToString("\n\n"), cards, changes.joinToString(" · "), parsed.rest)
    }

    // ---- What the chat changed

    private const val END = "(?: (?:stp|svp|s'il te plait|please|por favor|bitte))?[\\s.!?]*$"
    private val undo = Regex(
        "(?:annule(?: (?:ca|cela|le changement|la modification))?|remets?(?: (?:ca|cela|le|la|tout))? comme (?:avant|c'etait)|undo(?: (?:that|it|the change))?|" +
            "put (?:it|that) back|deshaz(?: eso)?|ruckgangig(?: machen)?)$END",
    )
    private val whatChanged = Regex(
        "(?:(?:qu'est[- ]ce que |c'est quoi ce que )?tu (?:as|viens de) (?:change\\w*|modifi\\w*|touche\\w*)(?: quoi)?(?: (?:dans|aux|les) (?:les )?(?:reglages|parametres))?|" +
            "qu'as[- ]tu (?:change|modifie|touche)(?: (?:dans|aux) (?:les )?(?:reglages|parametres))?|" +
            "(?:quels?|quelles?) (?:reglages?|parametres?|options?) as[- ]tu (?:change|modifie|touche)e?s?|" +
            "what (?:did you|have you) (?:change|changed|touch|touched)(?: in (?:the )?settings)?|" +
            "que has (?:cambiado|tocado)|was hast du (?:geandert|verstellt))$END",
    )

    private fun saved(pref: Pref<*>): JsonPrimitive = when (val v = pref.value) {
        is Boolean -> JsonPrimitive(v)
        else -> JsonPrimitive(v.toString())
    }

    private fun changedCards(m: ChatMessage) = m.cards.filter { it.cardType == CARD && it["was"] is JsonObject }

    private fun card(id: String?) = buildJsonObject {
        put("type", CARD)
        put("id", id.orEmpty())
    }

    /** Puts back what the last answer changed, when it changed something. */
    private fun undo(previous: List<ChatMessage>): Result? {
        val last = previous.lastOrNull { it.role == ChatRole.ASSISTANT } ?: return null
        val changed = changedCards(last).ifEmpty { return null }
        if (!Prefs.autoCommands.value) return null
        for (c in changed) {
            (c["was"] as JsonObject).forEach { (key, v) ->
                val value = v as? JsonPrimitive ?: return@forEach
                when (val pref = Prefs.find(key)) {
                    is BoolPref -> value.booleanOrNull?.let(pref::set)
                    is StringPref -> pref.set(value.content)
                    else -> {}
                }
            }
        }
        val names = changed.mapNotNull { AppSettings.find(it["id"].text().orEmpty())?.title?.invoke() }.joinToString(", ")
        val done = tr("set_ai_undone", mapOf("name" to names))
        return Result(if (Prefs.sayActions.value) done else "", changed.map { card(it["id"].text()) }, done, rest = false)
    }

    /** Each change made in this chat, with the message that asked for it. */
    private fun whatChanged(previous: List<ChatMessage>): Result {
        var asked = ""
        val lines = mutableListOf<String>()
        val ids = mutableListOf<String>()
        for (m in previous) {
            if (m.role == ChatRole.USER) {
                asked = m.text.lineSequence().first().take(80)
                continue
            }
            for (c in changedCards(m)) {
                val id = c["id"].text().orEmpty()
                val name = AppSettings.find(id)?.title?.invoke() ?: continue
                ids += id
                lines += "- " + tr("set_ai_log", mapOf("name" to name, "asked" to asked))
            }
        }
        val text = if (lines.isEmpty()) tr("set_ai_nothing") else tr("set_ai_history") + "\n" + lines.joinToString("\n")
        return Result(text, ids.distinct().map(::card), "", rest = false)
    }
}
