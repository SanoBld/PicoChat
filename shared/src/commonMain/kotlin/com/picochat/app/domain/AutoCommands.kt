package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr

/** Understands a change of effort typed or spoken in a message ("go to max") and applies it. Settings: [SettingsCommands]. */
object AutoCommands {
    private const val MAX_LENGTH = 160
    private const val VERB = "(?:mets?|met|passe|pousse[sz]?|active|go|set|switch|use|utilise|ponlo|pon|activa|aktiviere|stell)"
    private const val TO = "(?:(?:le|la|en|au|à|to|the|al|el)\\s+)*"
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** The command ends there, or goes on with the real request: "passe au max et explique...". Never "au minimum 3 oeufs". */
    private const val END = "(?=\\s*(?:$|[.,;:!]|(?:et|and|y|und|pour|for|para|stp|svp|please|s'il)\\b))"

    /** "mode max" alone or first: in the middle of a sentence it is about something else ("mon lave-linge en mode éco"). */
    private const val ALONE = "^\\s*(?:(?:en|in|im)\\s+)?"

    /** "passe en ...", or the mode by its own name. */
    private fun mode(names: String) = "(?:\\b$VERB\\s+$TO(?:mode\\s+)?|${ALONE}mode\\s+)(?:$names)$END"

    private val ultra = re(
        mode("ultra") + "|\\bultra[- ]mod(?:e|us)$END|^\\s*ultra\\s*[.!]?\\s*$|" +
            "\\b(?:fais|lance|do|run|start|haz|mach|starte)\\b.{0,20}(?:recherche (?:tr[èe]s )?approfondie|deep research|investigaci[óo]n profunda)",
    )
    private val max = re(
        mode("max|maximum|maximal|fond|m[áa]ximo") + "|" +
            "push\\s+(?:it\\s+)?to\\s+the\\s+(?:max|limit)|^\\s*(?:full power|puissance maximale|al m[áa]ximo|volle leistung)\\s*[.!]?\\s*$",
    )
    private val eco = re(
        mode("min|minimum|[ée]co|[ée]conomique|m[íi]nimo") + "|^\\s*(?:[ée]conomise la batterie|save battery|al m[íi]nimo)\\b",
    )
    private val balanced = re(
        mode("[ée]quilibr[ée]|normal|standard|balanced|equilibrado|ausgewogen") + "|" +
            "(?:remets?|retour|back to|vuelve)\\s+(?:(?:en|le|to|al)\\s+)*(?:mode\\s+)?(?:normal|standard|[ée]quilibr[ée]?)$END",
    )

    /** "c'est quoi le mode max ?": a question about a mode does not switch it on. */
    private val question = re(
        "^\\s*(?:c'est quoi|qu'est[- ]ce|qu[ei]|quel(?:le)?s?|comment|pourquoi|combien|what|how|why|which|is|does|qu[ée]|c[óo]mo|cu[áa]l|was|wie|warum|welche[rs]?)\\b",
    )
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
        return done.joinToString(" · ").ifEmpty { null }
    }
}
