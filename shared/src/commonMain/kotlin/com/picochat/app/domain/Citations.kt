package com.picochat.app.domain

/** The numbers of the web sources in an answer: "[2]" becomes a link that shows the site, "([site.org](https://...))". */
internal object Citations {
    private val fenced = Regex("```[\\s\\S]*?(?:```|$)|`[^`\\n]*`")
    // "[1]", "[1, 2]", "[1][2]", "[1], [2]". Not a link that already has its address.
    private val numbers = Regex("[ \\t]*((?:\\[\\d{1,2}(?:\\s*,\\s*\\d{1,2})*\\](?:, ?(?=\\[\\d))?)+)(?!\\()")

    /** Links after one fact: more than that hides the answer. Every source is listed under it anyway. */
    private const val MOST = 2
    private val number = Regex("\\d+")
    private val linked = Regex("[ \\t]*\\((?:\\[[^\\]\\n]{1,80}\\]\\(https?://[^)\\s]*\\)(?:, )?)+\\)")

    /** [sources]: address and site name, the first one is number 1. Unknown numbers are removed. */
    fun link(text: String, sources: List<Pair<String, String>>): String {
        if (sources.isEmpty() || '[' !in text) return text
        val out = StringBuilder()
        var at = 0
        for (code in fenced.findAll(text)) {
            out.append(linkPlain(text.substring(at, code.range.first), sources)).append(code.value)
            at = code.range.last + 1
        }
        return out.append(linkPlain(text.substring(at), sources)).toString()
    }

    private fun linkPlain(text: String, sources: List<Pair<String, String>>): String = text.replace(numbers) { m ->
        val cited = number.findAll(m.groupValues[1]).mapNotNull { sources.getOrNull(it.value.toInt() - 1) }.distinct().take(MOST).toList()
        if (cited.isEmpty()) return@replace ""
        cited.joinToString(", ", prefix = " (", postfix = ")") { (url, site) ->
            "[$site](${url.replace("(", "%28").replace(")", "%29").replace(" ", "%20")})"
        }
    }

    /** The text alone, for the voice and for the next question. */
    fun remove(text: String): String = text.replace(linked, "")
}
