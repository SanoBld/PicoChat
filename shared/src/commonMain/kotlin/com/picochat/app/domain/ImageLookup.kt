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

/** Finds a real picture for a subject ("Lyon, France") through Wikipedia: the AI never has to invent an address. */
object ImageLookup {
    private val cache = SuspendCache<String>()

    /** Address of the picture, or null. */
    suspend fun find(query: String, client: HttpClient = Http.api): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        return cache.get(q.lowercase()) { setOf(Strings.lang, "en").firstNotNullOfOrNull { lookup(it, q, client) } }
    }

    private suspend fun lookup(lang: String, q: String, client: HttpClient): String? {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=${q.encodeURLParameter()}" +
            "&gsrlimit=4&prop=pageimages&piprop=thumbnail&pithumbsize=900&format=json&origin=*"
        val body = runCatching { client.get(url).bodyAsText() }.getOrNull() ?: return null
        return parse(body)
    }

    internal fun parse(body: String): String? =
        runCatching { AppJson.parseToJsonElement(body) }.getOrNull().at("query").at("pages").obj()?.values.orEmpty()
            .sortedBy { it.at("index").number() ?: 99.0 }
            .firstNotNullOfOrNull { p -> p.at("thumbnail").at("source").text()?.takeIf { it.startsWith("http") } }
}
