package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.util.Http
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlin.io.encoding.Base64

data class WebResult(
    val title: String,
    val snippet: String,
    val url: String,
    /** What the page itself says about the question, "" when it was not opened. */
    val passages: String = "",
    /** Day the page was published or changed ("2026-12-20"), "" when unknown. */
    val date: String = "",
) {
    val domain: String get() = runCatching { Url(url).host.removePrefix("www.") }.getOrDefault(url)
}

/** Web search through the engine chosen in the settings. Falls back to DuckDuckGo when it returns nothing. */
object WebSearch {
    /** Setting value to name shown. */
    val engines: Map<String, String> = linkedMapOf(
        "duckduckgo" to "DuckDuckGo",
        "bing" to "Bing",
        "google" to "Google",
        "mojeek" to "Mojeek",
    )
    /** The other plain page of DuckDuckGo. */
    private const val DDG_LITE = "duckduckgo-lite"
    internal const val BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private const val TEXT_BROWSER = "Lynx/2.8.9rel.1 libwww-FM/2.14"

    /** Replaced in tests. */
    internal var client: HttpClient = Http.web

    /** [max] 0 = every result of the page. */
    suspend fun run(query: String, max: Int = 8, client: HttpClient = WebSearch.client): List<WebResult> {
        val chosen = Prefs.searchEngine.value
        val engines = listOf(chosen) + fallbacks(chosen)
        // Nothing for a long sentence: the words that matter may find something.
        val short = WebWords.keywords(query).take(6).joinToString(" ").takeIf { it.length > 2 && query.count { c -> c == ' ' } > 6 }
        val out = listOfNotNull(query, short).firstNotNullOfOrNull { q ->
            engines.firstNotNullOfOrNull { e -> one(e, q, client).ifEmpty { null } }
        }.orEmpty().distinctBy { it.url }
        return if (max > 0) out.take(max) else out
    }

    /** Google often refuses simple page requests: Bing takes over. A person who chose DuckDuckGo is never sent elsewhere. */
    private fun fallbacks(chosen: String): List<String> = when (chosen) {
        "duckduckgo" -> listOf(DDG_LITE)
        "google" -> listOf("bing", "duckduckgo")
        else -> listOf("duckduckgo")
    }

    private suspend fun one(engine: String, query: String, client: HttpClient): List<WebResult> = try {
        val q = query.encodeURLParameter(spaceToPlus = true)
        when (engine) {
            "bing" -> parseBing(page(client, "https://www.bing.com/search?q=$q&setlang=${Strings.lang}", BROWSER))
            "google" -> parseGoogle(page(client, "https://www.google.com/search?q=$q&hl=${Strings.lang}&num=10", TEXT_BROWSER))
            "mojeek" -> parseMojeek(page(client, "https://www.mojeek.com/search?q=$q", BROWSER))
            DDG_LITE -> parseDuckDuckGoLite(duckDuckGo("https://lite.duckduckgo.com/lite/", query, client))
            else -> parseDuckDuckGo(duckDuckGo("https://html.duckduckgo.com/html/", query, client))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun duckDuckGo(address: String, query: String, client: HttpClient): String {
        val form = parameters {
            append("q", query)
            region()?.let { append("kl", it) }
        }
        val resp = client.submitForm(address, form) {
            header(HttpHeaders.UserAgent, BROWSER)
            header(HttpHeaders.AcceptLanguage, Strings.lang)
        }
        return if (resp.status.value == 200) resp.bodyAsText() else ""
    }

    /** Results of the person's country first. English is spoken in too many places to choose one. */
    private fun region(): String? = when (Strings.lang) {
        "fr" -> "fr-fr"
        "de" -> "de-de"
        "es" -> "es-es"
        else -> null
    }

    private suspend fun page(client: HttpClient, url: String, userAgent: String): String {
        val resp = client.get(url) {
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.AcceptLanguage, Strings.lang)
        }
        return if (resp.status.value == 200) resp.bodyAsText() else ""
    }

    // ---- Result pages. The start tag of each result is found first, then the text up to the next one is read:
    // no long lazy regex over a whole page (they are slow and can overflow the stack on some engines).

    private fun clean(s: String): String = WebPages.unescape(s.replace(Regex("<[^>]*>"), "")).trim()

    private fun attr(tag: String, name: String): String? = Regex("\\b$name=(?:\"([^\"]*)\"|'([^']*)')").find(tag)?.groupValues?.let { it[1] + it[2] }?.replace("&amp;", "&")

    /** Splits a page into blocks that each begin with a match of [start]. */
    private fun blocks(html: String, start: Regex): List<String> {
        val at = start.findAll(html).map { it.range.first }.toList()
        return at.mapIndexed { i, from -> html.substring(from, at.getOrElse(i + 1) { html.length }) }
    }

    /** Inner text of the first element whose start tag matches [start]. */
    private fun inner(html: String, start: Regex, end: String): String? {
        val open = start.find(html) ?: return null
        val from = open.range.last + 1
        val to = html.indexOf(end, from)
        return if (to < 0) null else clean(html.substring(from, to))
    }

    private fun queryParam(url: String, name: String): String? = runCatching { Url(url).parameters[name] }.getOrNull()

    internal fun parseDuckDuckGo(html: String): List<WebResult> = parseDuck(html, "result__a", "result__snippet", "</a>")

    internal fun parseDuckDuckGoLite(html: String): List<WebResult> = parseDuck(html, "result-link", "result-snippet", "</td>")

    private fun parseDuck(html: String, link: String, snippet: String, snippetEnd: String): List<WebResult> =
        blocks(html, Regex("<a[^>]*class=[\"']$link[\"']")).mapNotNull { b ->
            val tag = b.substringBefore('>')
            var url = attr(tag, "href") ?: return@mapNotNull null
            if (url.startsWith("//")) url = "https:$url"
            url = queryParam(url, "uddg") ?: url
            // Ads go through duckduckgo.com/y.js
            if (!url.startsWith("http") || "duckduckgo.com/y.js" in url) return@mapNotNull null
            val title = clean(b.substringAfter('>').substringBefore("</a>"))
            WebResult(title, inner(b, Regex("class=[\"']$snippet[\"'][^>]*>"), snippetEnd).orEmpty(), url)
        }

    internal fun parseBing(html: String): List<WebResult> =
        blocks(html, Regex("<li class=\"b_algo\"")).mapNotNull { b ->
            val heading = b.substringAfter("<h2", "").substringBefore("</h2>")
            val link = Regex("<a[^>]*>").find(heading) ?: return@mapNotNull null
            val url = bingTarget(attr(link.value, "href") ?: return@mapNotNull null)
            if (!url.startsWith("http")) return@mapNotNull null
            WebResult(clean(heading.substring(link.range.last + 1)), inner(b, Regex("<p[^>]*>"), "</p>").orEmpty(), url)
        }

    /** Bing links go through a redirect that holds the real address in base64. */
    private fun bingTarget(url: String): String {
        val u = queryParam(url, "u")?.takeIf { it.startsWith("a1") } ?: return url
        val b64 = u.substring(2)
        return runCatching { Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(b64).decodeToString() }.getOrDefault(url)
    }

    internal fun parseGoogle(html: String): List<WebResult> {
        val out = Regex("<a href=\"/url\\?q=([^\"&]+)[^\"]*\"[^>]*>").findAll(html).mapNotNull { m ->
            val url = m.groupValues[1].decodeURLQueryComponent()
            val title = clean(html.substring(m.range.last + 1).substringBefore("</a>"))
            if (!url.startsWith("http") || "google.com" in url || title.length < 3) null else WebResult(title, "", url)
        }.distinctBy { it.url }.toList()
        return if (out.size < 2) emptyList() else out
    }

    internal fun parseMojeek(html: String): List<WebResult> =
        blocks(html, Regex("<a[^>]*class=\"title\"")).mapNotNull { b ->
            val url = attr(b.substringBefore('>'), "href") ?: return@mapNotNull null
            WebResult(clean(b.substringAfter('>').substringBefore("</a>")), inner(b, Regex("<p class=\"s\">"), "</p>").orEmpty(), url)
        }

    /**
     * Text for the AI, at most [maxChars]. The number of a source is its place in [list] + [first]: the AI writes it
     * after a fact, and the app turns it into a link. Not [numbered]: for a tiny model, which copies the numbers and the sites.
     */
    fun format(list: List<WebResult>, maxChars: Int, first: Int = 1, numbered: Boolean = true): String {
        val b = StringBuilder()
        for ((i, r) in list.withIndex()) {
            val about = listOf(r.domain, r.date).filter { it.isNotEmpty() }.joinToString(", ")
            // The extract chosen by the search engine is often the answer itself.
            val extract = r.snippet.take(240).takeIf { it.isNotEmpty() && it.take(40) !in r.passages }
            val text = listOfNotNull(extract, r.passages.ifEmpty { null }).joinToString("\n…\n")
            val head = if (numbered) "[${first + i}] ${WebPages.safe(r.title)} ($about)" else "${WebPages.safe(r.title)}:"
            val e = "$head\n${WebPages.safe(text)}".trim() + "\n\n"
            if (b.length + e.length > maxChars) {
                // The first source is never lost, only cut.
                if (b.isEmpty()) b.append(e.take(maxChars))
                break
            }
            b.append(e)
        }
        return b.toString().trim()
    }

    // ---- Preview picture of a result page

    private val thumbs = SuspendCache<String?>()
    private val metaTag = Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE)
    private val isPreview = Regex("(?:property|name)=[\"'](?:og:image|twitter:image)(?::secure_url)?[\"']", RegexOption.IGNORE_CASE)
    private val content = Regex("content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    /** og:image of a page, cached. Null when there is none. */
    suspend fun thumb(url: String): String? = thumbs.get(url) {
        // The tag is in the <head>: the start of the page is enough.
        val html = WebPages.download(url, 200_000) ?: return@get null
        previewImage(html, url)
    }

    internal fun previewImage(html: String, pageUrl: String): String? {
        val tag = metaTag.findAll(html).map { it.value }.firstOrNull { isPreview.containsMatchIn(it) } ?: return null
        val raw = content.find(tag)?.groupValues?.get(1)?.replace("&amp;", "&") ?: return null
        val page = Url(pageUrl)
        return when {
            raw.startsWith("http") -> raw
            raw.startsWith("//") -> "${page.protocol.name}:$raw"
            raw.startsWith("/") -> "${page.protocol.name}://${page.host}$raw"
            else -> null
        }
    }
}
