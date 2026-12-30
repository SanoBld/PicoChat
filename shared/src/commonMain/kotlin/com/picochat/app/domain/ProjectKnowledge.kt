package com.picochat.app.domain

import com.picochat.app.data.store.Project
import com.picochat.app.data.store.ProjectStore
import kotlin.math.ln

/**
 * What the model reads of a project's documents. All of them when they fit in what it can read; otherwise the passages
 * that match the question, found by the app (BM25): no second model to download, and the same on every device.
 */
object ProjectKnowledge {
    /** Characters of one passage. */
    private const val PASSAGE = 700

    internal class Passage(val file: String, val index: Int, val text: String) {
        val words: List<String> by lazy { words(text) + words(file) }
    }

    private val cache = mutableMapOf<String, List<Passage>>()

    private fun passages(project: Project): List<Passage> = project.files.filter { it.enabled }.flatMap { f ->
        // A document never changes once added: it is replaced by another one.
        cache.getOrPut("${project.id}/${f.id}/${f.chars}") { split(f.name, ProjectStore.text(project.id, f.id)) }
    }

    /** Cut at line ends, then at spaces, into passages of about [PASSAGE] characters. */
    internal fun split(file: String, text: String): List<Passage> {
        val out = mutableListOf<Passage>()
        val now = StringBuilder()
        fun flush() {
            if (now.isNotBlank()) out += Passage(file, out.size, now.toString().trim())
            now.clear()
        }
        for (line in text.lineSequence()) {
            var rest = line
            while (rest.length > PASSAGE) {
                val at = rest.lastIndexOf(' ', PASSAGE).takeIf { it > PASSAGE / 2 } ?: PASSAGE
                flush()
                now.append(rest, 0, at)
                flush()
                rest = rest.substring(at).trimStart()
            }
            if (now.length + rest.length > PASSAGE) flush()
            now.append(rest).append('\n')
        }
        flush()
        return out
    }

    /** Characters of the documents the AI reads. */
    fun size(project: Project): Int = project.files.filter { it.enabled }.sumOf { it.chars }

    /** Every document in full. */
    fun whole(project: Project): String = project.files.filter { it.enabled }.joinToString("\n\n") {
        "[${it.name}]\n${ProjectStore.text(project.id, it.id).trim()}"
    }

    /**
     * The passages to give with [question], at most [budget] characters, in the order of the documents.
     * [previous]: the question before, for "and the second one?". "" when nothing is about it.
     */
    fun excerpts(project: Project, question: String, budget: Int, previous: String = ""): String {
        val all = passages(project)
        if (all.isEmpty() || budget < 200) return ""
        if (all.sumOf { it.text.length } <= budget) return format(all, all)
        var ranked = rank(all, question)
        if (ranked.isEmpty() && previous.isNotEmpty()) ranked = rank(all, previous)
        // "Résume le document" shares no word with it: the beginnings are the best answer then.
        if (ranked.isEmpty() && aboutDocuments.containsMatchIn(question)) ranked = all.sortedBy { it.index }
        var room = budget
        val kept = mutableListOf<Passage>()
        for (p in ranked) {
            if (p.text.length > room) continue
            kept += p
            room -= p.text.length + p.file.length + 4
        }
        return format(kept, all)
    }

    /** True when a document clearly speaks of what is asked: no need to search the internet for it. */
    fun answers(project: Project, question: String): Boolean {
        if (aboutDocuments.containsMatchIn(question)) return size(project) > 0
        val asked = words(question).toSet()
        if (asked.size < 2) return false
        return passages(project).any { p -> asked.count { it in p.words } >= maxOf(2, (asked.size + 1) / 2) }
    }

    private fun format(kept: List<Passage>, all: List<Passage>): String {
        val order = all.withIndex().associate { (i, p) -> p to i }
        return kept.sortedBy { order[it] }.groupBy { it.file }.entries.joinToString("\n\n") { (file, parts) ->
            "[$file]\n" + parts.joinToString("\n…\n") { it.text }
        }
    }

    private fun rank(all: List<Passage>, question: String): List<Passage> {
        val asked = words(question).distinct()
        if (asked.isEmpty()) return emptyList()
        val average = all.sumOf { it.words.size }.toDouble() / all.size
        val weight = asked.associateWith { w ->
            val n = all.count { w in it.words }
            ln(1 + (all.size - n + 0.5) / (n + 0.5))
        }
        return all.map { p ->
            val score = asked.sumOf { w ->
                val f = p.words.count { it == w }
                if (f == 0) 0.0 else weight.getValue(w) * f * 2.2 / (f + 1.2 * (0.25 + 0.75 * p.words.size / average))
            }
            p to score
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }

    private val aboutDocuments = Regex(
        "\\b(?:documents?|docs?|fichiers?|files?|pdf|pi[èe]ces? jointes?|archivos?|documentos?|dateien|datei|dokumente?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val wordBreak = Regex("[^\\p{L}\\p{N}]+")
    private val stop = (
        "le la les un une des du de et ou est sont que qui quoi quel quelle dans pour par sur avec sans ce cette ces mon ma mes ton ta tes son sa ses " +
            "il elle ils elles je tu nous vous on ne pas plus moins comment combien quand où donne dis fait faire peux peut moi toi " +
            "the an and or is are was what which who how when where in of to for on with without my your his her its this that these those " +
            "do does can me you it be el los las y que en por para con der die das und ist sind wie was wo mit von zu ein eine"
        ).split(' ').map(::fold).toSet()

    private fun fold(word: String): String = buildString {
        for (c in word.lowercase()) {
            append(
                when (c) {
                    'à', 'â', 'ä', 'á' -> 'a'
                    'é', 'è', 'ê', 'ë' -> 'e'
                    'î', 'ï', 'í' -> 'i'
                    'ô', 'ö', 'ó' -> 'o'
                    'ù', 'û', 'ü', 'ú' -> 'u'
                    'ç' -> 'c'
                    'ñ' -> 'n'
                    else -> c
                },
            )
        }
    }

    /** Lower case, without accents, small words or plural "s". */
    internal fun words(text: String): List<String> = text.split(wordBreak).mapNotNull { raw ->
        val w = fold(raw)
        if (w.length < 2 || w in stop) null else if (w.length > 3 && (w.endsWith('s') || w.endsWith('x'))) w.dropLast(1) else w
    }
}
