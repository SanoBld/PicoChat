package com.picochat.app.domain

import com.picochat.app.platform.AppShare
import com.picochat.app.util.FilePick

data class GeneratedFile(val name: String, val content: String)

/** Changes asked to an existing file: its name and the text of the block. */
internal data class EditBlock(val range: IntRange, val name: String, val body: String)

/** Files written by the AI: ```file:name.ext ... ``` blocks, and ```edit:name.ext blocks that change one. */
object FileOutput {
    private val opening = Regex("```file:[ \\t]*([^\\n`]+?)[ \\t]*\\n")
    private val openingLoose = Regex("```file:[^\\n`]*\\n?")

    private val edit = Regex(
        "\\b(modifi\\w*|change[rz]?|ajoute[rz]?|corrige[rz]?|mets|remplace[rz]?|supprime[rz]?|surlign\\w*|update|edit|modify|add|fix|replace|remove|highlight|[äa]ndere|markiere|cambia|a[ñn]ade|resalta)(?![\\p{L}])",
        RegexOption.IGNORE_CASE,
    )

    fun requested(userText: String, previousHadFile: Boolean = false): Boolean =
        ToolIntent.file(userText) || (previousHadFile && edit.containsMatchIn(userText))

    private val named = Regex(
        "[\\p{L}\\p{N}_-]+\\.(txt|csv|tsv|json|md|xlsx|docx|pptx|odt|ods|odp|pdf|rtf|epub|zip|py|js|ts|kt|java|c|cpp|html|css|xml|svg|ics|vcf|yaml|sql|sh|" +
            "scad|obj|stl|ply|off|gltf|glb)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val types = listOf(
        "pdf" to "\\bpdf\\b", "pptx" to "\\b(?:pptx?|powerpoint|diaporama|diapos?(?:itives?)?|slides?|pr[ée]sentation|presentaci[óo]n|pr[äa]sentation)\\b",
        "odt" to "\\bodt\\b", "ods" to "\\bods\\b", "odp" to "\\bodp\\b", "rtf" to "\\brtf\\b", "epub" to "\\b(?:epub|ebook|e-book|livre num[ée]rique)\\b",
        "stl" to "\\bstl\\b", "obj" to "\\bfichier obj\\b|\\.obj\\b", "scad" to "\\b(?:scad|openscad)\\b", "ics" to "\\b(?:ics|ical|invitation de calendrier)\\b",
        "svg" to "\\bsvg\\b", "docx" to "\\b(?:docx?|word)\\b", "csv" to "\\bcsv\\b",
        "xlsx" to "\\b(?:xlsx?|excel|tableur|spreadsheet|hoja de c[áa]lculo)\\b", "json" to "\\bjson\\b", "html" to "\\bhtml\\b|page web|web ?page",
        "py" to "\\bpython\\b", "md" to "\\bmarkdown\\b", "txt" to "\\btxt\\b|fichier texte|text file",
        "docx" to "\\b(?:cv|r[ée]sum[ée]|lettre|letter|carta|rapport|report|bericht|informe|contrat|contract|devis|facture|invoice)\\b",
        "xlsx" to "\\b(?:tableau|table|tabelle|tabla|budget|planning)\\b",
    ).map { (type, words) -> type to Regex(words, RegexOption.IGNORE_CASE) }

    /** File name that fits the request, for a model too small to choose one. */
    fun suggestName(question: String): String =
        named.find(question)?.value ?: "document.${types.firstOrNull { it.second.containsMatchIn(question) }?.first ?: "txt"}"

    private val fence = Regex("(?m)^[ \\t]*```([\\w+-]*)[ \\t]*$")

    private val bare = Regex("(?m)^[ \\t]*file:[ \\t]*([^\\n`]+?\\.\\w{2,5})[ \\t]*\\n")

    /**
     * Finished answer to a request for a file: a block left open is closed, and when the model wrote a plain code block
     * instead of a file, that block becomes the file.
     */
    fun adopt(text: String, question: String, whole: Boolean = false): String {
        val done = adoptBlock(text, question)
        return if (whole && blocks(done).isEmpty()) wrap(done, suggestName(question)) ?: done else done
    }

    private const val FORMAT = "(?:word|excel|pdf|docx?|xlsx?|csv|txt|odt|ods|rtf|epub|texte?)"
    private val inFormat = Regex("\\s+(?:en|in|as|to|au format|als|im)(?: (?:a|an|un|ein))?(?: fichier| file| document)? $FORMAT(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    private val fileOf = Regex("(?<!\\p{L})(?:fichier|file|document|archivo|datei|dokument)(?: $FORMAT)?\\s+(?:avec|contenant|with|containing|con|mit)(?!\\p{L})\\s*", RegexOption.IGNORE_CASE)
    private val formatName = Regex("(?<!\\p{L})(fichier|file|document|tableau|table|archivo|datei|dokument|tabelle|tabla) $FORMAT(?![\\p{L}\\d])|(?<!\\p{L})$FORMAT (document|file|table)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val alone = Regex("(?<!\\p{L})(une?|an?|le|the|una?|eine?) (?:pdf|word|docx?|excel|csv|epub)(?= (?:sur|de|du|des|avec|pour|about|on|of|with|for|sobre|con|über|mit|für)(?!\\p{L}))", RegexOption.IGNORE_CASE)
    private val twice = Regex("\\b(un|une|a|un|una|ein|eine) (une?|an?|una|eine?|des|the|la|le|les)\\b", RegexOption.IGNORE_CASE)

    /** "crée un fichier Word avec une lettre" becomes "crée une lettre". */
    fun withoutFormat(question: String): String {
        val said = question.replace(inFormat, "").replace(alone) { it.groupValues[1] + " document" }.replace(fileOf, "").replace(formatName) { m ->
            (m.groupValues[1] + m.groupValues[2]).let { if (it.lowercase() in setOf("fichier", "file")) "document" else it }
        }.replace(twice) { it.groupValues[2] }.replace(Regex(" {2,}"), " ").trim()
        return said.ifEmpty { question }
    }

    fun isSheet(name: String): Boolean = name.substringAfterLast('.').lowercase() in setOf("csv", "tsv", "xlsx", "ods")

    private val announce = Regex("^(?:voici|voil[àa]|bien s[ûu]r|d'accord|here(?:'s| is)|sure|of course|aqu[íi] (?:tienes|est[áa])|claro|hier ist|nat[üu]rlich)\\b[^\\n]{0,200}\\s*\\n+(?:-{3,}\\s*\\n+)?", RegexOption.IGNORE_CASE)
    private val refusal = Regex("^(?:je suis )?(?:d[ée]sol[ée]|sorry|i'm sorry|i cannot|i can't|je ne peux pas|lo siento|tut mir leid|es tut mir leid)", RegexOption.IGNORE_CASE)
    private val dashes = Regex("^\\|?[\\s:|-]+\\|?$")

    /** The whole answer of a tiny model as the file [name]. Null when it is not the text of a document (a short refusal, a code file). */
    private fun wrap(text: String, name: String): String? {
        val said = text.trim()
        val body = said.replace(announce, "").trim().trim('`').trim()
        if ("```" in body || refusal.containsMatchIn(said)) return null
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val content = when {
            isSheet(name) -> {
                val rows = lines.filter { it.count { c -> c == '|' } >= 2 }.ifEmpty { null }
                    ?.filterNot(dashes::matches)?.map { row -> row.trim('|').split('|').joinToString(",") { cell -> cell.trim().replace("**", "").let { c -> if (',' in c) "\"$c\"" else c } } }
                    ?: lines.filter { ',' in it || ';' in it || '\t' in it }
                rows.takeIf { it.size >= 2 }?.joinToString("\n")
            }
            documents.containsMatchIn(name) || name.endsWith(".txt", true) -> body.takeIf { it.length >= 80 }
            else -> null
        } ?: return null
        return "```file:$name\n$content\n```"
    }

    private fun adoptBlock(text: String, question: String): String {
        if (blocks(text).isNotEmpty()) return text
        if (opening.containsMatchIn(text)) return text.trimEnd().trimEnd('`').trimEnd() + "\n```"
        // "file:list.csv" without the backticks, the rest is the file.
        bare.find(text)?.let { m -> return text.take(m.range.first) + "```file:${m.groupValues[1]}\n" + text.drop(m.range.last + 1).trimEnd().trimEnd('`').trimEnd() + "\n```" }
        val found = fence.findAll(text).toList()
        if (found.size < 2 || found[1].range.first - found[0].range.last < 12) return text
        return text.replaceRange(found[0].range, "```file:${suggestName(question)}")
    }

    /** Formats whose text may hold code blocks of its own: those do not end the file. */
    private val documents = Regex("\\.(md|docx|odt|pdf|rtf|epub|pptx|odp)$", RegexOption.IGNORE_CASE)

    /** Where the block that starts at [start] ends (the position of its closing marks), -1 when it is not finished. */
    private fun closing(text: String, start: Int, name: String): Int {
        if (!documents.containsMatchIn(name)) return text.indexOf("```", start)
        var at = start
        var inner = false
        while (at < text.length) {
            val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
            val line = text.substring(at, end).trim()
            if (line.startsWith("```")) {
                when {
                    inner -> inner = false
                    line.length > 3 -> inner = true
                    else -> return text.indexOf("```", at)
                }
            }
            at = end + 1
        }
        return -1
    }

    private fun clean(name: String) = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")

    /** Start and end of every finished file block, with the file. */
    private fun blocks(text: String, pattern: Regex = opening): List<Pair<IntRange, GeneratedFile>> {
        val out = mutableListOf<Pair<IntRange, GeneratedFile>>()
        var from = 0
        while (true) {
            val m = pattern.find(text, from) ?: return out
            val start = m.range.last + 1
            val name = clean(m.groupValues[1])
            val end = closing(text, start, name)
            if (end < 0) return out
            out += m.range.first..end + 2 to GeneratedFile(name, text.substring(start, end))
            from = end + 3
        }
    }

    private val editing = Regex("```edit:[ \\t]*([^\\n`]+?)[ \\t]*\\n")

    internal fun edits(text: String): List<EditBlock> = blocks(text, editing).map { (range, f) -> EditBlock(range, f.name, f.content) }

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
    suspend fun save(file: GeneratedFile, changed: ByteArray? = null): Boolean = FilePick.save(file.name, changed ?: bytes(file))

    /** Opens the share sheet of the phone with the file. */
    suspend fun share(file: GeneratedFile, changed: ByteArray? = null): Boolean = AppShare.file(file.name, changed ?: bytes(file))

    fun bytes(file: GeneratedFile): ByteArray = FileConvert.build(file.name, file.content) ?: file.content.encodeToByteArray()
}
