package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.l10n.Strings
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.fixed
import com.picochat.app.util.list
import com.picochat.app.util.number
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

data class GeoPoint(val lat: Double, val lon: Double)

data class MapRoute(val points: List<GeoPoint>, val km: Double, val minutes: Int, val roads: List<String>)

/**
 * Maps from OpenStreetMap (Nominatim + OSM routing).
 *  - "Where am I?" / "route from A to B" in the question gives a map card.
 *  - The AI can act on the map with hidden tags: [[map-point: place]] [[map-route: A => B ; car]] [[map-clear]]
 */
object MapService {
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val where = re(
        "o[uù] (?:suis[- ]je|je suis|on est|me trouve)|ma position|where am i|my location|where are we|wo bin ich|d[oó]nde estoy",
    )
    private val route = re(
        "itin[ée]raire|trajet|\\broute\\b|chemin pour|comment (?:aller|me rendre|se rendre|j'y vais)|" +
            "how (?:do i|to|can i) (?:get|go|drive|walk)|directions?|navigate|wie komme ich|c[oó]mo llego",
    )
    private val map = re(
        "\\bcarte\\b|\\bmaps?\\b|marqueur|marque[rz]? |place[rz]? un point|ajoute[rz]? un point|un point sur|trajet|itin[ée]raire|" +
            "\\broute\\b|where am i|ma position|on the map|auf der karte|en el mapa",
    )
    private const val END = "(?=\\s+(?:en|by|[àa] pied|[àa] v[ée]lo|on foot|zu fu[ßs]|mit|via)\\s|\\s+(?:[àa] pied|[àa] v[ée]lo|on foot|zu fu[ßs])|[?.!]|$)"
    private val fromTo = re("(?:^|\\s)(?:de|depuis|from|von|desde)\\s+(.+?)\\s+(?:[àa]|vers|jusqu'[àa]u?|to|nach|hasta)\\s+(.+?)$END")
    private val toOnly = re("(?:^|\\s)(?:[àa]|vers|jusqu'[àa]u?|chez|to|nach|hasta)\\s+(.+?)$END")
    private val hereWords = re("^(?:chez moi|ici|ma position|here|my location|moi|me)$")
    private val tag = Regex("\\[\\[map-(point|route|clear)\\s*:?\\s*([^\\]]*)\\]\\]")

    fun needsNetwork(q: String): Boolean = where.containsMatchIn(q) || route.containsMatchIn(q)
    fun mapIntent(q: String): Boolean = map.containsMatchIn(q)
    fun hasTags(s: String): Boolean = tag.containsMatchIn(s)

    /** Given to the AI so it knows it can act on the map. */
    const val HINT = "You can control the map shown to the user with hidden tags written in your answer (the user does not see them): " +
        "[[map-point: place name or address]] adds a marker, [[map-route: A => B ; car]] draws a route (A can be left out = the " +
        "user's position; use car, foot or bike), [[map-clear]] clears the map. Use them only when the user asks to mark, show or " +
        "trace something, one tag per point, and keep the visible answer short."

    suspend fun build(q: String, client: HttpClient = Http.api): CardResult? = quiet {
        when {
            where.containsMatchIn(q) -> here()
            route.containsMatchIn(q) -> askedRoute(q)?.let { (from, to) -> routeBetween(from, to, modeOf(q), client) }
            else -> null
        }
    }

    private suspend fun <T> quiet(block: suspend () -> T?): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun position(): Place? =
        (ChatHooks.place()?.takeIf { it.lat != null } ?: ChatHooks.refreshPlace())?.takeIf { it.lat != null && it.lon != null }

    private fun point(p: GeoPoint) = JsonArray(listOf(JsonPrimitive(p.lat), JsonPrimitive(p.lon)))

    private fun mark(p: GeoPoint, label: String) = buildJsonObject {
        put("lat", p.lat)
        put("lon", p.lon)
        put("label", label)
    }

    private fun Place.point() = GeoPoint(lat ?: 0.0, lon ?: 0.0)

    private suspend fun here(): CardResult? {
        val me = position() ?: return null
        val p = me.point()
        val card = buildJsonObject {
            put("type", "map")
            put("mode", "here")
            put("title", me.label)
            put("sub", me.address)
            put("pts", JsonArray(listOf(point(p))))
            put("marks", JsonArray(listOf(mark(p, me.label))))
        }
        val summary = "Current position of the user: ${me.address.ifEmpty { me.label }} (lat ${fixed(p.lat, 5)}, lon ${fixed(p.lon, 5)}). " +
            "A map with their position is shown. Describe where they are in one or two sentences."
        return CardResult(card, summary, "step_map", me.label)
    }

    /** Coordinates of a place name, or null. Places near the person come first. */
    suspend fun geocode(place: String, client: HttpClient = Http.api): GeoPoint? {
        val near = ChatHooks.place()?.takeIf { it.lat != null && it.lon != null }?.point()
            ?.let { "&viewbox=${it.lon - 0.6},${it.lat + 0.6},${it.lon + 0.6},${it.lat - 0.6}" }.orEmpty()
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&q=${place.encodeURLParameter()}" +
            "&accept-language=${Strings.lang}$near"
        val first = AppJson.parseToJsonElement(client.get(url).bodyAsText()).list().firstOrNull() ?: return null
        return GeoPoint(first.at("lat").number() ?: return null, first.at("lon").number() ?: return null)
    }

    /** Route through [points], in order. [mode]: car, foot or bike. */
    suspend fun routeVia(points: List<GeoPoint>, mode: String, client: HttpClient = Http.api): MapRoute? {
        if (points.size < 2) return null
        val path = points.joinToString(";") { "${it.lon},${it.lat}" }
        val url = "https://routing.openstreetmap.de/routed-$mode/route/v1/driving/$path?overview=full&geometries=geojson&steps=true"
        return parseRoute(AppJson.parseToJsonElement(client.get(url).bodyAsText()))
    }

    /** The route through the points of a card the person edited, ready to merge into it. Null when there is none. */
    suspend fun reroute(points: List<Pair<Double, Double>>, mode: String): JsonObject? {
        val r = routeVia(points.map { (lat, lon) -> GeoPoint(lat, lon) }, mode) ?: return null
        return buildJsonObject {
            put("km", r.km)
            put("min", r.minutes)
            put("pts", JsonArray(r.points.map(::point)))
        }
    }

    internal fun parseRoute(j: JsonElement): MapRoute? {
        val r = j.at("routes").list().firstOrNull() ?: return null
        val coords = r.at("geometry").at("coordinates").list().mapNotNull { c ->
            val xy = c.list()
            GeoPoint(xy.getOrNull(1).number() ?: return@mapNotNull null, xy.getOrNull(0).number() ?: return@mapNotNull null)
        }
        if (coords.isEmpty()) return null
        // At most ~250 points: a smooth line, light to save in the chat.
        val every = (coords.size + 249) / 250
        val line = coords.filterIndexed { i, _ -> i % every == 0 || i == coords.lastIndex }
        val roads = r.at("legs").list().flatMap { it.at("steps").list() }
            .mapNotNull { s ->
                val name = s.at("name").text().orEmpty().trim()
                val km = (s.at("distance").number() ?: 0.0) / 1000
                if (name.isEmpty() || km < 0.3) null else name to km
            }
            .distinctBy { it.first }.map { (name, km) -> "$name (${fixed(km, 1)} km)" }
        return MapRoute(line, (r.at("distance").number() ?: 0.0) / 1000, ((r.at("duration").number() ?: 0.0) / 60).roundToInt(), roads)
    }

    private fun modeOf(q: String): String = when {
        re("[àa] pied|on foot|walk|zu fu[ßs]|a pie|\\bfoot\\b").containsMatchIn(q) -> "foot"
        re("v[ée]lo|bike|cycl|fahrrad|bici").containsMatchIn(q) -> "bike"
        else -> "car"
    }

    private fun clean(s: String) = s.replace(re("^(?:(?:la|le|les|the)\\s+|l['’])"), "").trim()

    /** (from or null, to) of a question, or null. */
    internal fun askedRoute(q: String): Pair<String?, String>? {
        fromTo.find(q)?.let { return clean(it.groupValues[1]) to clean(it.groupValues[2]) }
        val to = toOnly.find(q)?.let { clean(it.groupValues[1]) } ?: return null
        return if (to.length < 2) null else null to to
    }

    /** A route card between two named places ([from] null = the person's position). */
    suspend fun routeBetween(from: String?, to: String, mode: String, client: HttpClient = Http.api): CardResult? {
        val fromHere = from.isNullOrEmpty() || hereWords.matches(from)
        val me = if (fromHere) position() ?: return null else null
        val a = me?.point() ?: geocode(from.orEmpty(), client) ?: return null
        val fromName = me?.label ?: from.orEmpty()
        val b = geocode(to, client) ?: return null
        val r = routeVia(listOf(a, b), mode, client) ?: return null
        val card = buildJsonObject {
            put("type", "map")
            put("mode", mode)
            put("from", fromName)
            put("to", to)
            put("km", r.km)
            put("min", r.minutes)
            put("pts", JsonArray(r.points.map(::point)))
            put("marks", JsonArray(listOf(mark(a, fromName), mark(b, to))))
        }
        val by = when (mode) {
            "foot" -> "on foot"
            "bike" -> "by bike"
            else -> "by car"
        }
        val roads = if (r.roads.isEmpty()) "" else "Main roads: ${r.roads.take(8).joinToString(", ")}. "
        val summary = "Route $by from $fromName to $to: ${fixed(r.km, 1)} km, about ${r.minutes} min. $roads" +
            "A map with the route is shown. Describe the trip briefly (distance, time, main roads). Do not invent other steps."
        return CardResult(card, summary, "step_map", "$fromName → $to")
    }

    /** Applies the [[map-...]] tags of [raw] to the cards of an answer. Returns the new list. */
    suspend fun applyTags(cards: List<JsonObject>, raw: String, client: HttpClient = Http.api): List<JsonObject> {
        var out = cards
        for (m in tag.findAll(raw)) {
            val arg = m.groupValues[2].trim()
            when (m.groupValues[1]) {
                "clear" -> out = out.filterNot { it.cardType == "map" }
                "point" -> if (arg.isNotEmpty()) quiet { geocode(arg, client) }?.let { out = withMark(out, mark(it, arg)) }
                "route" -> {
                    val ends = arg.substringBefore(';').split("=>", "->", "→").map(::clean)
                    if (ends.last().isEmpty()) continue
                    val mode = modeOf(arg.substringAfter(';', ""))
                    val r = quiet { routeBetween(if (ends.size > 1) ends.first() else null, ends.last(), mode, client) } ?: continue
                    out = out.filterNot { it.cardType == "map" } + r.card
                }
            }
        }
        return out
    }

    private fun withMark(cards: List<JsonObject>, mark: JsonObject): List<JsonObject> {
        val i = cards.indexOfFirst { it.cardType == "map" }
        if (i < 0) {
            return cards + buildJsonObject {
                put("type", "map")
                put("mode", "marks")
                put("pts", JsonArray(emptyList()))
                put("marks", JsonArray(listOf(mark)))
            }
        }
        val card = cards[i]
        val mode = card["mode"].text().let { if (it == "here") "marks" else it }
        val next = JsonObject(card + mapOf("marks" to JsonArray(card["marks"].list() + mark), "mode" to JsonPrimitive(mode)))
        return cards.toMutableList().also { it[i] = next }
    }
}
