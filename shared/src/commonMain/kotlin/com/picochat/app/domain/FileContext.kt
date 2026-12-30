package com.picochat.app.domain

/** The hidden context of a question is a list of titled parts. The text of its files is needed again for the next questions. */
internal object FileContext {
    private const val FILE = "File: "
    private val title = Regex("^--- (File: .+|Verified data|Map control|Phone data .*|Project documents|Web results for .*|Note|App action) ---$", RegexOption.MULTILINE)

    /** The files whose text is in [context]. */
    fun read(context: String): List<Attachment> {
        if (FILE !in context) return emptyList()
        val parts = title.findAll(context).toList()
        return parts.mapIndexedNotNull { i, m ->
            val name = m.groupValues[1]
            if (!name.startsWith(FILE)) return@mapIndexedNotNull null
            val end = parts.getOrNull(i + 1)?.range?.first ?: context.length
            Attachment(name.removePrefix(FILE), context.substring(m.range.last + 1, end).trim('\n'))
        }
    }

    /** The same files written as context, cut to [maxChars] in all. */
    fun write(files: List<Attachment>, maxChars: Int): String {
        if (files.isEmpty() || maxChars < 200) return ""
        val share = maxChars / files.size
        return files.joinToString("") { "--- $FILE${it.name} ---\n${it.text.take(share)}\n\n" }
    }
}
