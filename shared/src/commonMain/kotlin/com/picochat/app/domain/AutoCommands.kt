package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr

/** Understands short commands typed or spoken in a message ("go to max", "turn off web search") and applies them. */
object AutoCommands {
    private const val MAX_LENGTH = 160
    private const val VERB = "(?:mets?|met|passe|pousse[sz]?|active|go|set|switch|use|utilise|ponlo|pon|activa|aktiviere|stell)"
    private const val TO = "(?:(?:le|la|en|au|à|to|the|al|el)\\s+)*"
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** The command ends there, or goes on with the real request: "passe au max et explique...". Never "au minimum 3 oeufs". */
    private const val END = "(?=\\s*(?:$|[.,;:!]|(?:et|and|y|und|pour|for|para|stp|svp|please|s'il)\\b))"

    private val ultra = re(
        "\\bmode\\s+ultra\\b|\\bultra[- ]mod(?:e|us)\\b|\\b$VERB\\s+$TO(?:mode\\s+)?ultra$END|^\\s*ultra\\s*[.!]?\\s*$|" +
            "\\b(?:fais|lance|do|run|start|haz|mach|starte)\\b.{0,20}(?:recherche (?:tr[èe]s )?approfondie|deep research|investigaci[óo]n profunda)",
    )
    private val max = re(
        "\\bmode\\s+(?:max|maximum|maximal)\\b|\\b$VERB\\s+$TO(?:max|maximum|fond|m[áa]ximo)$END|" +
            "push\\s+(?:it\\s+)?to\\s+the\\s+(?:max|limit)|^\\s*(?:full power|puissance maximale|al m[áa]ximo|volle leistung)\\s*[.!]?\\s*$",
    )
    private val eco = re(
        "\\bmode\\s+(?:[ée]co|minimum|[ée]conomique)\\b|\\b$VERB\\s+$TO(?:min|minimum|[ée]co|m[íi]nimo)$END|" +
            "^\\s*(?:[ée]conomise la batterie|save battery|al m[íi]nimo)\\b",
    )
    private val balanced = re(
        "\\bmode\\s+(?:[ée]quilibr[ée]|normal|standard|balanced|equilibrado|ausgewogen)|" +
            "(?:remets?|retour|back to|vuelve)\\s+(?:(?:en|le|to|al)\\s+)*(?:normal|standard|[ée]quilibr)",
    )

    /** "c'est quoi le mode max ?": a question about a mode does not switch it on. */
    private val question = re(
        "^\\s*(?:c'est quoi|qu'est[- ]ce|qu[ei]|quel(?:le)?s?|comment|pourquoi|combien|what|how|why|which|is|does|qu[ée]|c[óo]mo|cu[áa]l|was|wie|warum|welche[rs]?)\\b",
    )
    private const val WEB = "(?:la\\s+)?(?:recherche\\s+(?:web|internet)|web search|b[úu]squeda web)"
    private val webOn = re("\\b(?:active|allume|mets?|enable|turn on|activa)\\s+$WEB")
    private val webOff = re("(?:d[ée]sactive|coupe|[ée]teins|arr[êe]te|turn off|disable|stop|desactiva)\\s+$WEB")

    fun effort(text: String): Effort? = when {
        text.length > MAX_LENGTH || question.containsMatchIn(text) -> null
        ultra.containsMatchIn(text) -> Effort.ULTRA
        max.containsMatchIn(text) -> Effort.MAX
        eco.containsMatchIn(text) -> Effort.ECO
        balanced.containsMatchIn(text) -> Effort.BALANCED
        else -> null
    }

    /** Applies the commands found in [text]. Returns what was done (for the timeline and the AI), or null. */
    fun apply(text: String): String? {
        if (!Prefs.autoCommands.value || text.length > MAX_LENGTH || question.containsMatchIn(text)) return null
        val done = mutableListOf<String>()
        effort(text)?.let {
            it.apply()
            done += tr("cmd_mode", mapOf("mode" to tr("power_${it.id}")))
        }
        if (webOff.containsMatchIn(text)) {
            Prefs.webSearch.set(false)
            Prefs.webAuto.set(false)
            done += tr("cmd_web_off")
        } else if (webOn.containsMatchIn(text)) {
            Prefs.webSearch.set(true)
            done += tr("cmd_web_on")
        }
        return done.joinToString(" · ").ifEmpty { null }
    }
}
