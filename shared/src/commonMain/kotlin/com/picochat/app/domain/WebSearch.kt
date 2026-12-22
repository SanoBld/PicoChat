package com.picochat.app.domain

import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.util.Http
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import io.ktor.http.parameters
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlin.io.encoding.Base64

data class WebResult(val title: String, val snippet: String, val url: String) {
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
    private const val BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    private const val TEXT_BROWSER = "Lynx/2.8.9rel.1 libwww-FM/2.14"

    /** [max] 0 = every result of the page. */
    suspend fun run(query: String, max: Int = 8, client: HttpClient = Http.web): List<WebResult> {
        val chosen = Prefs.searchEngine.value
        val out = (listOf(chosen) + fallbacks(chosen)).firstNotNullOfOrNull { e -> one(e, query, client).ifEmpty { null } }.orEmpty()
        return if (max > 0) out.take(max) else out
    }

    /** Google often refuses simple page requests: Bing takes over. A person who chose DuckDuckGo is never sent elsewhere. */
    private fun fallbacks(chosen: String): List<String> = when (chosen) {
        "duckduckgo" -> emptyList()
        "google" -> listOf("bing", "duckduckgo")
        else -> listOf("duckduckgo")
    }

    private suspend fun one(engine: String, query: String, client: HttpClient): List<WebResult> = try {
        val q = query.encodeURLParameter(spaceToPlus = true)
        when (engine) {
            "bing" -> parseBing(page(client, "https://www.bing.com/search?q=$q&setlang=${Strings.lang}", BROWSER))
            "google" -> parseGoogle(page(client, "https://www.google.com/search?q=$q&hl=${Strings.lang}&num=10", TEXT_BROWSER))
            "mojeek" -> parseMojeek(page(client, "https://www.mojeek.com/search?q=$q", BROWSER))
            else -> {
                val resp = client.submitForm("https://html.duckduckgo.com/html/", parameters { append("q", query) }) {
                    header(HttpHeaders.UserAgent, BROWSER)
                }
                if (resp.status.value == 200) parseDuckDuckGo(resp.bodyAsText()) else emptyList()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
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

    private val numericEntity = Regex("&#([xX][0-9a-fA-F]+|[0-9]+);")

    private fun clean(s: String): String = s
        .replace(Regex("<[^>]*>"), "")
        .replace(numericEntity) { m ->
            val code = m.groupValues[1].let { if (it[0] in "xX") it.drop(1).toIntOrNull(16) else it.toIntOrNull() }
            // Above 0xFFFF: emoji, not worth a pair of surrogates here.
            if (code != null && code in 1..0xFFFF) code.toChar().toString() else ""
        }
        .replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .trim()

    private fun attr(tag: String, name: String): String? = Regex("\\b$name=\"([^\"]*)\"").find(tag)?.groupValues?.get(1)?.replace("&amp;", "&")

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

    internal fun parseDuckDuckGo(html: String): List<WebResult> =
        blocks(html, Regex("<a[^>]*class=\"result__a\"")).mapNotNull { b ->
            val tag = b.substringBefore('>')
            var url = attr(tag, "href") ?: return@mapNotNull null
            if (url.startsWith("//")) url = "https:$url"
            url = queryParam(url, "uddg") ?: url
            // Ads go through duckduckgo.com/y.js
            if (!url.startsWith("http") || "duckduckgo.com/y.js" in url) return@mapNotNull null
            val title = clean(b.substringAfter('>').substringBefore("</a>"))
            WebResult(title, inner(b, Regex("class=\"result__snippet\"[^>]*>"), "</a>").orEmpty(), url)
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

    /** Text for the AI, cut to [maxChars] so it fits the context. */
    fun format(list: List<WebResult>, maxChars: Int): String {
        val b = StringBuilder()
        for ((i, r) in list.withIndex()) {
            val e = "[${i + 1}] ${r.title}\n${r.snippet}\n${r.url}\n\n"
            if (b.length + e.length > maxChars) break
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
        val html = Http.web.prepareGet(url) { header(HttpHeaders.UserAgent, BROWSER) }.execute { resp ->
            // The tag is in the <head>: the start of the page is enough.
            val ch = resp.bodyAsChannel()
            val buf = ByteArray(200_000)
            var n = 0
            while (n < buf.size) {
                val r = ch.readAvailable(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            buf.decodeToString(0, n)
        }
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

/** Decides when a message needs the web, and makes local questions precise. */
object WebIntent {
    private const val LOCAL =
        "m[ée]t[ée]o|weather|wetter|\\bclima\\b|quel temps|temps qu'il|near me|nearby|pr[èe]s de (?:moi|chez)|autour de moi|" +
            "in der n[äa]he|cerca de m[ií]|horaires?|ouvert|opening hours"
    private val local = Regex(LOCAL, RegexOption.IGNORE_CASE)
    private val needs = Regex(
        "$LOCAL|temperature|temp[ée]rature|aujourd'hui|ce soir|demain|maintenant|en ce moment|actualit|" +
            "derni[èe]res? (?:news|nouvelles)|\\bnews\\b|latest|today|tonight|tomorrow|right now|" +
            "heute|morgen|jetzt|aktuell|noticias|\\bhoy\\b|ma[ñn]ana|ahora|" +
            "\\bprix\\b|\\bcours\\b|\\bprice\\b|\\bpreis\\b|\\bprecio\\b|bitcoin|\\bscore\\b|r[ée]sultat|\\bmatch\\b|classement|[ée]lection|" +
            "\\b202[5-9]\\b|qui est (?:le|la) (?:pr[ée]sident|premier)|who is the (?:president|prime)",
        RegexOption.IGNORE_CASE,
    )

    fun needsWeb(text: String): Boolean = needs.containsMatchIn(text)

    /** Adds the city to local questions ("météo" -> "météo Mulhouse"). */
    fun augment(query: String): String {
        val city = if (Prefs.locationEnabled.value) ChatHooks.place()?.city.orEmpty() else ""
        if (city.isEmpty() || !local.containsMatchIn(query) || query.contains(city, ignoreCase = true)) return query
        return "$query $city"
    }
}

/** "[[search: query]]" tags written by the model when it decides to look something up. */
object SelfSearch {
    private val tag = Regex("\\[\\[search:\\s*([^\\]]*?)\\]\\]")

    fun hasTag(s: String): Boolean = tag.containsMatchIn(s)

    fun queries(s: String): List<String> = tag.findAll(s)
        .map { it.groupValues[1].replace("\"", "").trim() }
        .filter { it.length in 3..100 }
        .distinct().take(3).toList()
}
