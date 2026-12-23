package com.picochat.app.domain

import com.picochat.app.platform.AppShare
import com.picochat.app.util.FilePick

data class GeneratedFile(val name: String, val content: String)

/** Files written by the AI: ```file:name.ext ... ``` blocks. */
object FileOutput {
    private val opening = Regex("```file:([^\\s`]+)[ \\t]*\\n")
    private val openingLoose = Regex("```file:[^\\s`]+[ \\t]*\\n?")

    private val ask = Regex(
        "fichier|file|t[ée]l[ée]charg|download|export|datei|archivo|descarg|\\.(txt|csv|json|md|xlsx?|docx?|pdf|py|js|html|xml)\\b|" +
            "excel|tableur|spreadsheet|tabelle|hoja de c",
        RegexOption.IGNORE_CASE,
    )

    // "make me a CV / a budget table / a report": a file even without the word "file".
    private val make = Regex(
        "\\b(cr[ée]+(?:e|er|ez)?|fais|faire|fait|g[ée]n[èe]re[rz]?|[ée]cris|r[ée]dige[rz]?|pr[ée]pare[rz]?|make|create|generate|write|" +
            "draft|prepare|erstelle|schreibe|crea|genera|escribe)(?!\\p{L})[^.\\n]{0,45}\\b(tableau|table|cv|r[ée]sum[ée]|lettre|letter|" +
            "rapport|report|planning|budget|document|facture|invoice|contrat|contract|devis|tabelle|bericht|brief|informe|carta|hoja)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val edit = Regex(
        "(modifie|change|ajoute|corrige|mets|remplace|supprime|update|edit|modify|add|fix|replace|remove|[äa]ndere|cambia|a[ñn]ade)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun requested(userText: String, previousHadFile: Boolean = false): Boolean =
        ask.containsMatchIn(userText) || make.containsMatchIn(userText) || (previousHadFile && edit.containsMatchIn(userText))

    /** Start and end of every finished file block, with the file. */
    private fun blocks(text: String): List<Pair<IntRange, GeneratedFile>> {
        val out = mutableListOf<Pair<IntRange, GeneratedFile>>()
        var from = 0
        while (true) {
            val m = opening.find(text, from) ?: return out
            val start = m.range.last + 1
            val end = text.indexOf("```", start)
            if (end < 0) return out
            val name = m.groupValues[1].replace(Regex("[\\\\/:*?\"<>|]"), "_")
            out += m.range.first..end + 2 to GeneratedFile(name, text.substring(start, end))
            from = end + 3
        }
    }

    fun extract(text: String): List<GeneratedFile> = blocks(text).map { it.second }

    /** The text without its file blocks (they are shown as cards). */
    fun hide(text: String): String {
        var out = text
        for ((range, _) in blocks(text).asReversed()) out = out.removeRange(range)
        return out.trim()
    }

    /** Turns file blocks into normal code blocks (used when no file was asked for). */
    fun strip(text: String): String = text.replace(openingLoose, "```\n")

    /** Asks where to save. False when cancelled. */
    suspend fun save(file: GeneratedFile): Boolean = FilePick.save(file.name, bytes(file))

    /** Opens the share sheet of the phone with the file. */
    suspend fun share(file: GeneratedFile): Boolean = AppShare.file(file.name, bytes(file))

    private fun bytes(file: GeneratedFile) = FileConvert.build(file.name, file.content) ?: file.content.encodeToByteArray()
}
