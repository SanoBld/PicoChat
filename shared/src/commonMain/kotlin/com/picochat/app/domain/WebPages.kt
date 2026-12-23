package com.picochat.app.domain

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.ln

/** Opens the best results of a search and keeps only what answers the question. No AI is used: it must be quick on a phone. */
object WebPages {
    private const val PAGE_BYTES = 1_200_000
    private const val PAGE_MS = 6_000L

    /** Pages that show nothing without an account, a video player or JavaScript. */
    private val unreadable = listOf(
        "youtube.com", "youtu.be", "facebook.com", "instagram.com", "tiktok.com", "x.com", "twitter.com", "pinterest.com",
        "linkedin.com", "maps.google.com", "play.google.com", "apps.apple.com",
    )
    private val notPage = Regex("\\.(?:pdf|docx?|xlsx?|pptx?|zip|jpe?g|png|gif|webp|mp[34]|csv)(?:[?#].*)?$", RegexOption.IGNORE_CASE)

    internal fun readable(url: String): Boolean {
        val host = runCatching { Url(url).host.lowercase() }.getOrDefault("")
        // Never an address of the home network.
        if (!url.startsWith("http") || '.' !in host || host.last().isDigit() || ':' in host || host.endsWith(".local")) return false
        return unreadable.none { host == it || host.endsWith(".$it") } && !notPage.containsMatchIn(url)
    }

    /**
     * Best results first, the [count] first readable ones with their passages about [question].
     * [maxChars]: room for all the passages.
     */
    suspend fun read(
        results: List<WebResult>,
        question: String,
        count: Int,
        maxChars: Int,
        client: HttpClient = WebSearch.client,
    ): List<WebResult> = coroutineScope {
        val ranked = rank(results, question)
        if (count <= 0) return@coroutineScope ranked
        // One more than needed: a page is often slow or empty.
        val opened = ranked.filter { readable(it.url) }.take(count + 1).map { r ->
            async { r to download(r.url, PAGE_BYTES, client)?.let(::parse) }
        }.awaitAll().filter { (_, page) -> page != null && page.lines.sumOf { it.length } >= 200 }.take(count)
        if (opened.isEmpty()) return@coroutineScope ranked
        val room = maxChars / opened.size
        val full = opened.mapNotNull { (r, page) ->
            val found = passages(page!!.lines, question, room, r.title)
            if (found.isEmpty()) null else r.copy(passages = found, date = page.date)
        }
        full + ranked.filter { r -> full.none { it.url == r.url } }
    }

    /** The order of the search engine, corrected by the words of the question found in the title and the extract. Two results per site. */
    internal fun rank(results: List<WebResult>, question: String): List<WebResult> {
        val stems = WebWords.stems(question)
        val perSite = mutableMapOf<String, Int>()
        return results.withIndex().sortedByDescending { (i, r) ->
            val text = WebWords.fold("${r.title} ${r.snippet}")
            val found = if (stems.isEmpty()) 0.0 else stems.count { WebWords.has(text, it) }.toDouble() / stems.size
            found - i * 0.08
        }.map { it.value }.filter { r ->
            val n = perSite.getOrElse(r.domain) { 0 } + 1
            perSite[r.domain] = n
            n <= 2
        }
    }

    // ---- Download

    /** Start of a web page, at most [maxBytes]. Null when it is not a page, too slow, or refused. */
    internal suspend fun download(url: String, maxBytes: Int, client: HttpClient = WebSearch.client): String? = try {
        withTimeoutOrNull(PAGE_MS) {
            client.prepareGet(url) {
                header(HttpHeaders.UserAgent, WebSearch.BROWSER)
                header(HttpHeaders.Accept, "text/html,application/xhtml+xml")
            }.execute { resp ->
                val type = resp.contentType()
                if (resp.status.value != 200 || (type != null && type.contentSubtype !in listOf("html", "xhtml+xml", "plain"))) return@execute null
                val ch = resp.bodyAsChannel()
                var buf = ByteArray(minOf(maxBytes, 64_000))
                var n = 0
                while (n < maxBytes) {
                    if (n == buf.size) buf = buf.copyOf(minOf(maxBytes, n * 2))
                    val r = ch.readAvailable(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
                decode(buf, n, type?.parameter("charset"))
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private val metaCharset = Regex("<meta[^>]{0,200}charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE)

    /** UTF-8, or the western encoding that old pages still use. */
    private fun decode(bytes: ByteArray, size: Int, charset: String?): String {
        val name = charset ?: metaCharset.find(bytes.decodeToString(0, minOf(size, 2_048)))?.groupValues?.get(1)
        if (name == null || !(name.startsWith("iso-8859-1", true) || name.equals("windows-1252", true))) return bytes.decodeToString(0, size)
        return buildString(size) { for (i in 0 until size) append(western(bytes[i].toInt() and 0xFF)) }
    }

    /** Windows-1252: the codes 0x80-0x9F hold a few signs, the rest is the same as Unicode. */
    private fun western(code: Int): Char = when (code) {
        0x80 -> '€'
        0x85 -> '…'
        0x91, 0x92 -> '\''
        0x93, 0x94 -> '"'
        0x96, 0x97 -> '-'
        0x9C -> 'œ'
        else -> code.toChar()
    }

    // ---- HTML to text

    internal class Page(val lines: List<String>, val date: String)

    private val hidden = setOf("script", "style", "noscript", "svg", "template", "nav", "footer", "aside", "iframe", "button", "select", "form", "head")
    private val inline = setOf("script", "style", "noscript", "svg", "template", "button")
    private val newLine = setOf(
        "p", "div", "br", "tr", "table", "ul", "ol", "dl", "dt", "dd", "section", "article", "main", "header", "blockquote", "figure", "figcaption", "pre",
    )
    private val dateMeta = Regex(
        "(?:article:modified_time|article:published_time|og:updated_time|datePublished|dateModified)\"?'?[^0-9<>]{1,30}(20\\d\\d-\\d\\d-\\d\\d)",
    )
    private val junk = Regex(
        "cookie|newsletter|javascript|s'abonner|abonnez-vous|subscribe|sign up|log ?in\\b|se connecter|all rights reserved|tous droits reserves|" +
            "^\\d+ (?:languages|langues|sprachen|idiomas)$|publicite|advertis|partager sur|share on|datenschutz|privacy policy",
    )

    internal fun parse(html: String): Page {
        val date = dateMeta.findAll(html).map { it.groupValues[1] }.maxOrNull().orEmpty()
        val main = region(html, "main") ?: region(html, "article")
        val lines = main?.let { useful(text(it)) }?.takeIf { l -> l.sumOf { it.length } >= 400 } ?: useful(text(html))
        return Page(lines, date)
    }

    /** From the first <[tag]> to the last end of it. */
    private fun region(html: String, tag: String): String? {
        val from = html.indexOf("<$tag", ignoreCase = true)
        val to = html.lastIndexOf("</$tag", ignoreCase = true)
        return if (from in 0 until to) html.substring(from, to) else null
    }

    /** "[12]", "[note 1]", "[citation needed]": the AI would take them for the numbers of its own sources. */
    private val footnote = Regex("\\[(?:\\d{1,3}|[a-z]|(?:note|nb|n) ?\\d{1,3}|[a-z ]{3,24}(?:needed|verification) ?|ref\\. [^\\]]{1,20}|update)\\]")
    private val references = Regex(
        "^# (?:notes|references|notes et references|notes and references|external links|liens externes|see also|voir aussi|bibliograph|" +
            "einzelnachweise|weblinks|siehe auch|referencias|enlaces externos|vease tambien|comments|commentaires|related|a lire aussi)",
    )

    /** Without the parts at the end of an article that only name other pages. */
    private fun withoutReferences(lines: Sequence<String>): Sequence<String> {
        var inside = false
        return lines.filter { l ->
            if (l.startsWith("# ")) inside = references.containsMatchIn(WebWords.fold(l))
            !inside && !l.startsWith("- ↑") && !l.startsWith("- ^")
        }
    }

    private fun useful(text: String): List<String> = withoutReferences(text.lineSequence()).map { it.replace(footnote, "").trim(' ', '|') }.filter { l ->
        // Menus and buttons are short lines without figures.
        val keep = l.startsWith("# ") || l.length >= 40 || (l.length >= 4 && l.any(Char::isDigit))
        keep && !(l.length < 220 && junk.containsMatchIn(WebWords.fold(l)))
    }.distinct().toList()

    /** One pass over the page, without regular expressions: they are slow and can overflow the stack on such long texts. */
    private fun text(html: String): String {
        val out = StringBuilder()
        val unclosed = mutableSetOf<String>()
        var inRow = false // a table row stays on one line
        // A line break in the source is only a space: the tags make the lines.
        fun add(from: Int, to: Int) {
            for (k in from until to) out.append(if (html[k] == '\n' || html[k] == '\r') ' ' else html[k])
        }
        var i = 0
        while (i < html.length) {
            val open = html.indexOf('<', i)
            if (open < 0) {
                add(i, html.length)
                break
            }
            add(i, open)
            if (html.startsWith("<!--", open)) {
                val end = html.indexOf("-->", open)
                i = if (end < 0) html.length else end + 3
                continue
            }
            var nameEnd = open + 1
            if (nameEnd < html.length && html[nameEnd] == '/') nameEnd++
            val nameStart = nameEnd
            while (nameEnd < html.length && html[nameEnd].isLetterOrDigit()) nameEnd++
            if (nameEnd == nameStart && html.getOrNull(open + 1) != '!') {
                out.append('<') // "a < b"
                i = open + 1
                continue
            }
            val name = html.substring(nameStart, nameEnd).lowercase()
            val opening = nameStart == open + 1
            i = tagEnd(html, nameEnd)
            if (opening && name in hidden && name !in unclosed && html[(i - 2).coerceAtLeast(0)] != '/') {
                val after = skip(html, name, i)
                if (after < 0) unclosed += name else i = after
                // Style and icons sit in the middle of sentences.
                out.append(if (name in inline || inRow) ' ' else '\n')
            } else {
                if (name == "tr" || name == "table") inRow = opening && name == "tr"
                when {
                    name == "td" || name == "th" -> out.append(if (opening) " | " else " ")
                    name == "li" -> out.append(if (opening) "\n- " else "\n")
                    name.length == 2 && name[0] == 'h' && name[1] in '1'..'6' -> out.append(if (opening) "\n# " else "\n")
                    inRow && name != "tr" && name in newLine -> out.append(' ')
                    name in newLine -> out.append('\n')
                }
            }
        }
        return unescape(out.toString()).lineSequence().map(::oneSpace).filter { it.isNotEmpty() }.joinToString("\n")
    }

    /** Index after the '>' of a tag. A '>' inside a quoted value does not count. */
    private fun tagEnd(html: String, from: Int): Int {
        var quote = ' '
        for (i in from until minOf(html.length, from + 60_000)) {
            val c = html[i]
            when {
                quote != ' ' -> if (c == quote) quote = ' '
                (c == '"' || c == '\'') && html[i - 1] == '=' -> quote = c
                c == '>' -> return i + 1
            }
        }
        val end = html.indexOf('>', from)
        return if (end < 0) html.length else end + 1
    }

    /** Index after the end of the element [name] opened just before [from], or -1. The same element can be inside. */
    private fun skip(html: String, name: String, from: Int): Int {
        val nests = name != "script" && name != "style"
        var depth = 1
        var at = from
        while (true) {
            val close = html.indexOf("</$name", at, ignoreCase = true)
            if (close < 0) return -1
            if (nests) {
                // Only up to the end just found: looking through the whole page each time would be slow.
                for (k in at until close) {
                    if (html[k] == '<' && html.startsWith(name, k + 1, ignoreCase = true) && !html[k + 1 + name.length].isLetterOrDigit()) depth++
                }
            }
            at = tagEnd(html, close + name.length + 2)
            if (--depth == 0) return at
        }
    }

    private fun oneSpace(line: String): String = buildString(line.length) {
        for (c in line) if (!c.isWhitespace()) append(c) else if (isNotEmpty() && last() != ' ') append(' ')
    }.trim()

    private val entity = Regex("&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});")
    private val named = mapOf(
        "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ", "amp" to "&", "rsquo" to "'", "lsquo" to "'", "ldquo" to "\"",
        "rdquo" to "\"", "laquo" to "«", "raquo" to "»", "hellip" to "…", "ndash" to "-", "mdash" to "-", "euro" to "€", "pound" to "£", "deg" to "°",
        "middot" to "·", "times" to "×", "eacute" to "é", "Eacute" to "É", "egrave" to "è", "agrave" to "à", "Agrave" to "À", "ecirc" to "ê",
        "ccedil" to "ç", "ocirc" to "ô", "ucirc" to "û", "ugrave" to "ù", "icirc" to "î", "acirc" to "â", "iuml" to "ï", "euml" to "ë",
        "uuml" to "ü", "Uuml" to "Ü", "ouml" to "ö", "Ouml" to "Ö", "auml" to "ä", "Auml" to "Ä", "szlig" to "ß", "ntilde" to "ñ",
        "aacute" to "á", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "oelig" to "œ", "thinsp" to " ", "ensp" to " ", "emsp" to " ", "shy" to "",
    )

    /** "&eacute;" and "&#233;" to "é". */
    internal fun unescape(s: String): String = if ('&' !in s) s else s.replace(entity) { m ->
        val e = m.groupValues[1]
        if (e[0] != '#') return@replace named[e] ?: m.value
        val code = if (e[1] in "xX") e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
        when (code) {
            null, 0 -> ""
            in 1..0xFFFF -> code.toChar().toString()
            in 0x10000..0x10FFFF -> charArrayOf((0xD7C0 + (code shr 10)).toChar(), (0xDC00 + (code and 0x3FF)).toChar()).concatToString()
            else -> ""
        }
    }

    /** A page must not be able to use the hidden tags of the app or the control words of a model. */
    internal fun safe(s: String): String = s.replace("[[", "(").replace("]]", ")").replace("<|", "< ").replace("|>", " >")
        .replace("```", "'''").replace("<think", "< think").replace("</think", "< /think")

    // ---- Passages

    /** Pages answer with other words than the question: "how tall" is a "height" in "metres". */
    private val families = listOf(
        "\\btall\\b|\\bhow high\\b|\\bheight|\\bhauteur|\\bmesure|\\bhoch\\b|\\balto\\b|\\baltura" to "height hauteur tall metre meter altura hohe",
        "\\bhabitant|\\bpopulation|\\bpeople live|\\binhabitant|\\bhabitantes|\\beinwohner" to "population habitant inhabitant poblacion einwohner",
        "\\bprix\\b|\\bcout|\\bprice|\\bcost|\\bhow much\\b|\\bprecio|\\bcuesta|\\bpreis|\\bkostet" to "prix price tarif cout cost precio preis € $ euro",
        "\\binvent|\\bfound|\\bfond|\\bcree\\b|\\bcreat|\\berfund|\\bgegrundet" to "invent founded founder fonde creat cree develop erfund designed",
        "\\bsort|\\brelease|\\bcome out|\\berschein|\\bestren" to "release sortie sorti lance launch erschein lanzamiento date",
        "\\bhoraire|\\bouvert|\\bopening|\\bhorario|\\boffnungszeit" to "horaire ouvert ferme open closed horario geoffnet",
        "\\bage\\b|\\bold\\b|\\bborn|\\bne\\b|\\bnee\\b|\\bedad|\\balt\\b" to "ne nee naissance born birth nacido geboren",
        "\\bpresident|\\bceo\\b|\\bpdg\\b|\\bministre|\\bminister|\\bmaire\\b|\\bmayor|\\balcalde|\\bburgermeister" to
            "incumbent current actuel depuis since elected elu nomme amtierend seit desde",
        "\\bhow long\\b|\\blongueur|\\blength|\\bwie lang|\\blongitud" to "length longueur long lange longitud km kilometre kilometer mile",
        "\\bweigh|\\bpoids|\\bpese|\\bgewicht|\\bwiegt|\\bpesa\\b|\\bpeso\\b" to "weight poids masse mass gewicht peso kg lb tonne",
        "\\bhow far\\b|\\bdistance|\\bdistancia|\\bentfern|\\bwie weit" to "distance km kilometre kilometer mile entfernung distancia",
    ).map { (ask, words) -> Regex(ask) to words.split(' ') }

    /** The answer is a figure. */
    private val measure = Regex(
        "\\bcombien|\\bquel (?:age|prix)|\\bhauteur|\\btaille|\\bpopulation|\\bprix|\\bquand|\\bhow (?:tall|many|much|old|big|far|high|long)|\\bwhen\\b|" +
            "\\bprice|\\bdate|\\bcuant|\\bcuando|\\bprecio|\\bwann\\b|\\bwie (?:viel|hoch|alt|gross|weit)|\\bpreis",
    )

    private fun related(question: String): List<String> {
        val q = WebWords.fold(question)
        return families.filter { it.first.containsMatchIn(q) }.flatMap { it.second }
    }

    private const val PASSAGE = 320
    private val sentence = Regex("(?<=[.!?])\\s+")

    /** The parts of a page called [title] that speak about [question], the best one first, at most [maxChars]. */
    internal fun passages(lines: List<String>, question: String, maxChars: Int, title: String = ""): String {
        val parts = pieces(lines)
        if (parts.isEmpty()) return ""
        val stems = WebWords.stems(question)
        val folded = parts.map(WebWords::fold)
        val others = related(question)
        val hits = folded.map { p -> stems.map { WebWords.has(p, it) } }
        // A word found everywhere on the page says less than a rare one.
        // The subject of the page is not what is looked for in it.
        val subject = WebWords.fold(title)
        val weight = stems.indices.map { s ->
            ln(1.0 + parts.size.toDouble() / (1 + hits.count { it[s] })) * if (WebWords.has(subject, stems[s])) 0.25 else 1.0
        }
        val figures = measure.containsMatchIn(WebWords.fold(question))
        val exact = WebWords.keywords(question).map(WebWords::fold).filterNot { WebWords.has(subject, it) }
        val scores = parts.indices.map { i ->
            var score = 0.0
            stems.indices.forEach { s -> if (hits[i][s]) score += weight[s] }
            score += others.count { WebWords.has(folded[i], it) }.coerceAtMost(2)
            // "tall" rather than "taller", a sentence rather than a row of a table.
            score += exact.count { WebWords.has(folded[i], it, whole = true) } * 0.5
            if (score > 0 && parts[i].endsWith('.')) score += 0.4
            if (parts[i].any(Char::isDigit)) score *= if (figures) 1.5 else 1.15
            // The start of a page sums it up.
            score + 0.6 * (1.0 - i.toDouble() / parts.size) + if (i < 3) 0.3 else 0.0
        }
        // A passage far from the best one is only noise for a small model, and time to read it.
        val enough = (scores.maxOrNull() ?: 0.0) * 0.45
        val kept = mutableListOf<Int>()
        var room = maxChars
        for (i in parts.indices.sortedByDescending { scores[it] }) {
            if (scores[i] <= 0 || scores[i] < enough) break
            if (parts[i].length + 3 > room) {
                if (kept.isEmpty()) return parts[i].take(maxChars)
                continue
            }
            kept += i
            room -= parts[i].length + 3
        }
        return kept.joinToString("\n…\n") { parts[it] }
    }

    /** Lines put together or cut into parts of about the same length. A title goes with what follows it. */
    private fun pieces(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        val part = StringBuilder()
        fun flush() {
            if (part.isNotBlank()) out += part.toString()
            part.clear()
        }
        for (line in lines) {
            val title = line.startsWith("# ")
            if (title) flush()
            for (s in if (line.length > PASSAGE) line.split(sentence) else listOf(line)) {
                if (part.isNotEmpty() && part.length + s.length > PASSAGE) flush()
                if (part.isNotEmpty()) part.append(if (part.endsWith('.') && !s.startsWith("- ")) ' ' else '\n')
                part.append(if (title) s.removePrefix("# ") + ":" else s.take(PASSAGE * 2))
            }
        }
        flush()
        return out
    }
}
