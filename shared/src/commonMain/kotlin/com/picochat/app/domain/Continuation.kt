package com.picochat.app.domain

/** Goes on with an answer that was stopped or reached its length limit. */
internal object Continuation {
    private const val TAIL = 120
    private const val MAX_OVERLAP = 400
    private const val MIN_OVERLAP = 6

    /** What is already written, without its last word when it may be cut in two. */
    fun base(text: String, unfinished: Boolean = false): String {
        // The app closed the file of an answer that was cut: it is open again.
        val t = text.trimEnd().let { if (unfinished && "```file:" in it) it.removeSuffix("```").trimEnd() else it }
        if (t.isEmpty() || !t.last().isLetterOrDigit()) return t
        val cut = t.indexOfLast { it.isWhitespace() }
        // A very long "word" (a link, a language written without spaces) stays as it is.
        return if (cut > 0 && t.length - cut < 30) t.substring(0, cut).trimEnd() else t
    }

    fun request(base: String): String =
        "Continue your last answer from the exact point where it stopped. Write only what comes next: no introduction, nothing repeated. " +
            "It ended with:\n${base.takeLast(TAIL)}"

    private fun insideCode(text: String) = text.lineSequence().count { it.trimStart().startsWith("```") } % 2 == 1

    /** [base] followed by [next], without the words the model wrote again. */
    fun join(base: String, next: String): String {
        var new = next.trimStart('…')
        // The code block is still open: a new opening line would close it.
        if (insideCode(base) && new.trimStart().startsWith("```")) new = "\n" + new.trimStart().substringAfter('\n', "")
        val start = new.trimStart()
        val overlap = (minOf(base.length, start.length, MAX_OVERLAP) downTo MIN_OVERLAP).firstOrNull { base.regionMatches(base.length - it, start, 0, it) }
        if (overlap != null) return base + start.substring(overlap)
        if (new.isEmpty() || base.isEmpty()) return base + new
        val glued = !new.first().isWhitespace() && !base.last().isWhitespace() && new.first() !in ".,;:!?)]}…"
        return if (glued) "$base $new" else base + new
    }
}

/** Small models sometimes write the same words without end. */
internal object Repetition {
    private const val MIN_UNIT = 16
    private const val MAX_UNIT = 240
    private const val TIMES = 5
    private const val ROWS = 8
    private const val LONG_CELL = 20

    /** A table whose rows all say the same thing, with only another number: the model has nothing left to say. Keeps two of them. */
    private fun rows(text: CharSequence): Int? {
        var end = text.lastIndexOf('\n')
        var same: Set<String>? = null
        val starts = ArrayList<Int>(ROWS)
        while (starts.size < ROWS) {
            if (end <= 0) return null
            val start = text.lastIndexOf('\n', end - 1) + 1
            val row = text.subSequence(start, end)
            if (!row.trimStart().startsWith('|')) return null
            val cells = row.split('|').map { it.trim() }.filter { c -> c.count { it.isLetter() } >= LONG_CELL }.toSet()
            same = same?.intersect(cells) ?: cells
            if (same.isEmpty()) return null
            starts += start
            end = start - 1
        }
        return starts[ROWS - 3]
    }

    /** Length to keep when [text] ends with the same words over and over, or null. Code and tables may repeat themselves. */
    fun cut(text: CharSequence): Int? {
        rows(text)?.let { return it }
        val n = text.length
        for (unit in MIN_UNIT..MAX_UNIT) {
            if (unit * TIMES > n) return null
            if (text[n - 1] != text[n - 1 - unit]) continue
            var same = 0
            while (same < unit * (TIMES - 1) && text[n - 1 - same] == text[n - 1 - same - unit]) same++
            if (same < unit * (TIMES - 1)) continue
            val piece = text.subSequence(n - unit, n)
            if (piece.count { it.isLetter() } < unit / 2 || text.lineSequence().count { it.trimStart().startsWith("```") } % 2 == 1) return null
            return n - unit * (TIMES - 1)
        }
        return null
    }
}
