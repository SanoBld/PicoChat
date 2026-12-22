package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.tr

/** Power presets of the chat (also used by the chat tools sheet). */
enum class PowerMode(val id: String, val temperature: Double, val maxTokens: Int, val contextSize: Int) {
    ECO("eco", 0.5, 512, 2048),
    BALANCED("balanced", 0.7, 1024, 4096),
    MAX("max", 0.8, 3072, 8192),
    ULTRA("ultra", 0.6, 4096, 16384);

    fun apply() {
        Prefs.ultraMode.set(this == ULTRA)
        Prefs.temperature.set(temperature)
        Prefs.maxTokens.set(maxTokens)
        Prefs.contextSize.set(contextSize)
    }

    companion object {
        /** The preset that matches the current settings, or null. */
        fun current(): PowerMode? = entries.firstOrNull {
            Prefs.ultraMode.value == (it == ULTRA) && Prefs.maxTokens.value == it.maxTokens && Prefs.contextSize.value == it.contextSize
        }
    }
}

/** Understands short commands typed or spoken in a message ("go to max", "turn off web search") and applies them. */
object AutoCommands {
    private const val MAX_LENGTH = 160
    private const val VERB = "(?:mets?|met|passe|pousse[sz]?|active|go|set|switch|use|utilise|ponlo|pon|activa|aktiviere|stell)"
    private const val TO = "(?:(?:le|la|en|au|à|to|the|al|el)\\s+)*"
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val ultra = re("\\bultra\\b|recherche (?:tr[èe]s )?approfondie|deep research|investigaci[óo]n profunda")
    private val max = re(
        "mode\\s+(?:max|maximum|maximal)\\b|\\b$VERB\\s+$TO(?:max\\b|maximum|fond)|pousse[sz]?\\s+(?:au\\s+|à\\s+)?(?:max|maximum|fond)|" +
            "push\\s+(?:it\\s+)?to\\s+the\\s+(?:max|limit)|full power|puissance maximale|al m[áa]ximo|volle leistung",
    )
    private val eco = re(
        "mode\\s+(?:[ée]co|minimum|[ée]conomique)\\b|\\b$VERB\\s+$TO(?:min\\b|minimum|[ée]co\\b)|au minimum|" +
            "[ée]conomise la batterie|save battery|al m[íi]nimo",
    )
    private val balanced = re(
        "mode\\s+(?:[ée]quilibr[ée]|normal|standard|balanced|equilibrado|ausgewogen)|" +
            "(?:remets?|retour|back to|vuelve)\\s+(?:(?:en|le|to|al)\\s+)*(?:normal|standard|[ée]quilibr)",
    )
    private const val WEB = "(?:la\\s+)?(?:recherche\\s+(?:web|internet)|web search|b[úu]squeda web)"
    private val webOn = re("\\b(?:active|allume|mets?|enable|turn on|activa)\\s+$WEB")
    private val webOff = re("(?:d[ée]sactive|coupe|[ée]teins|arr[êe]te|turn off|disable|stop|desactiva)\\s+$WEB")

    fun powerMode(text: String): PowerMode? = when {
        text.length > MAX_LENGTH -> null
        ultra.containsMatchIn(text) -> PowerMode.ULTRA
        max.containsMatchIn(text) -> PowerMode.MAX
        eco.containsMatchIn(text) -> PowerMode.ECO
        balanced.containsMatchIn(text) -> PowerMode.BALANCED
        else -> null
    }

    /** Applies the commands found in [text]. Returns what was done (for the timeline and the AI), or null. */
    fun apply(text: String): String? {
        if (!Prefs.autoCommands.value || text.length > MAX_LENGTH) return null
        val done = mutableListOf<String>()
        powerMode(text)?.let {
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
