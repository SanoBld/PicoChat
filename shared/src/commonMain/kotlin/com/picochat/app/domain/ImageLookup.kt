package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.l10n.Strings
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.number
import com.picochat.app.util.obj
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Finds a real picture for a subject ("Lyon, France") through Wikipedia: the AI never has to invent an address. */
object ImageLookup {
    data class Found(val url: String, val title: String, val page: String)

    /** Only pictures found are kept: after a refusal or a cut connection, "retry" asks again. */
    private val found = mutableMapOf<String, Found>()
    private val lock = Mutex()

    /** The picture, or null. */
    suspend fun find(query: String, client: HttpClient = Http.api): Found? {
        val q = query.trim()
        if (q.isEmpty()) return null
        lock.withLock { found[q.lowercase()] }?.let { return it }
        val new = setOf(Strings.lang, "en").firstNotNullOfOrNull { lookup(it, q, client) } ?: return null
        lock.withLock { found[q.lowercase()] = new }
        return new
    }

    private suspend fun lookup(lang: String, q: String, client: HttpClient): Found? {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${q.encodeURLParameter()}" +
            "&gsrlimit=4&prop=pageimages&piprop=thumbnail&pithumbsize=900&format=json&origin=*"
        val body = try {
            client.get(url).bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return parse(body, q, lang)
    }

    /** The page named like the query, else the best result that has a picture. */
    internal fun parse(body: String, query: String = "", lang: String = "en"): Found? =
        runCatching { AppJson.parseToJsonElement(body) }.getOrNull().at("query").at("pages").obj()?.values.orEmpty()
            .sortedWith(compareBy({ !it.at("title").text().equals(query, ignoreCase = true) }, { it.at("index").number() ?: 99.0 }))
            .firstNotNullOfOrNull { p ->
                val src = p.at("thumbnail").at("source").text()?.takeIf { it.startsWith("http") } ?: return@firstNotNullOfOrNull null
                val title = p.at("title").text() ?: query
                Found(src, title, "https://$lang.wikipedia.org/wiki/" + title.replace(' ', '_').encodeURLPath())
            }
}
