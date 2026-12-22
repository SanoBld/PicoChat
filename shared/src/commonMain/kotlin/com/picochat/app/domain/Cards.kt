package com.picochat.app.domain

import com.picochat.app.data.model.AppJson
import com.picochat.app.data.store.Prefs
import com.picochat.app.l10n.Strings
import com.picochat.app.util.Http
import com.picochat.app.util.at
import com.picochat.app.util.list
import com.picochat.app.util.number
import com.picochat.app.util.nowMillis
import com.picochat.app.util.text
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.time.Instant

/** A visual card and what the AI must know about it. */
data class CardResult(
    /** "type" is calc, weather, score, map or genimg. */
    val card: JsonObject,
    /** Given to the AI as context. */
    val summary: String,
    /** Translation key of the timeline step. */
    val step: String,
    val detail: String,
    /** The card is the whole answer: the AI writes nothing. */
    val only: Boolean = false,
)

val JsonObject.cardType: String get() = this["type"].text().orEmpty()

/** Exact data for cards: calculations, weather (Open-Meteo), scores (ESPN). The app fetches, the AI only comments. */
object CardService {
    private val weatherAsk = Regex(
        "m[ée]t[ée]o|weather|wetter|\\bclima\\b|quel temps|temps qu'il|qu'il fait|forecast|pr[ée]visions",
        RegexOption.IGNORE_CASE,
    )
    private val scoreAsk = Regex("\\bscore\\b|r[ée]sultat|\\bmatch\\b|gagn[ée]|\\bwon\\b|resultado|ergebnis|spiel", RegexOption.IGNORE_CASE)

    /** True when answering needs the internet (weather, scores), not the local calculator. */
    fun needsNetwork(q: String): Boolean =
        Calculator.find(q) == null && (weatherAsk.containsMatchIn(q) || scoreAsk.containsMatchIn(q))

    suspend fun build(q: String, client: HttpClient = Http.api): CardResult? = try {
        Calculator.find(q) ?: when {
            weatherAsk.containsMatchIn(q) -> weather(q, client)
            scoreAsk.containsMatchIn(q) -> score(q, client)
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun json(client: HttpClient, url: String): JsonElement = AppJson.parseToJsonElement(client.get(url).bodyAsText())

    // ---- Weather

    private val cityAsk = Regex(
        "(?:^|\\s)(?:à|a|in|en|pour|for|de|im|para)\\s+(\\p{L}[\\p{L}'\\-]*(?:\\s+\\p{L}[\\p{L}'\\-]*){0,2})",
        RegexOption.IGNORE_CASE,
    )
    private val notCity = Regex(
        "(?:^|\\s+)(?:aujourd'hui|demain|ce soir|maintenant|ce week-end|today|tomorrow|tonight|now|heute|morgen|hoy|ma[ñn]ana)(?:\\s.*)?$",
        RegexOption.IGNORE_CASE,
    )

    internal fun cityFrom(q: String): String? =
        cityAsk.find(q.replace(Regex("[?!.,]"), " "))?.groupValues?.get(1)?.replace(notCity, "")?.trim()?.takeIf { it.length >= 2 }

    private suspend fun weather(q: String, client: HttpClient): CardResult? {
        val here = if (Prefs.locationEnabled.value) ChatHooks.place()?.city else null
        val place = cityFrom(q) ?: here?.takeIf { it.isNotEmpty() } ?: return null
        val geo = "https://geocoding-api.open-meteo.com/v1/search?name=${place.encodeURLParameter()}&count=1&language=${Strings.lang}"
        val g = json(client, geo).at("results").list().firstOrNull() ?: return null
        val name = listOfNotNull(g.at("name").text(), g.at("country").text()).joinToString(", ")
        val forecast = "https://api.open-meteo.com/v1/forecast?latitude=${g.at("latitude").text()}&longitude=${g.at("longitude").text()}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,relative_humidity_2m,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=5"
        return weatherCard(name, json(client, forecast))
    }

    private fun JsonElement?.round(): Int = number()?.roundToInt() ?: 0

    internal fun weatherCard(place: String, j: JsonElement): CardResult? {
        val cur = j.at("current")
        if (cur.at("temperature_2m").number() == null) return null
        val daily = j.at("daily")
        fun col(name: String, i: Int) = daily.at(name).list().getOrNull(i).round()
        val days = daily.at("time").list().mapIndexed { i, day ->
            buildJsonObject {
                put("d", day.text())
                put("code", col("weather_code", i))
                put("max", col("temperature_2m_max", i))
                put("min", col("temperature_2m_min", i))
                put("rain", col("precipitation_probability_max", i))
            }
        }
        val card = buildJsonObject {
            put("type", "weather")
            put("place", place)
            put("temp", cur.at("temperature_2m").round())
            put("feels", cur.at("apparent_temperature").round())
            put("code", cur.at("weather_code").round())
            put("day", cur.at("is_day").number() == 1.0)
            put("wind", cur.at("wind_speed_10m").round())
            put("hum", cur.at("relative_humidity_2m").round())
            put("days", JsonArray(days))
        }
        fun v(key: String) = card[key].text()
        val next = days.joinToString("; ") { "${it["d"].text()} ${it["min"].text()} to ${it["max"].text()}°C rain ${it["rain"].text()}%" }
        val summary = "Exact weather data for $place (Open-Meteo): now ${v("temp")}°C (feels ${v("feels")}°C), WMO code ${v("code")}, " +
            "wind ${v("wind")} km/h, humidity ${v("hum")}%. Next days: $next. A weather card with all numbers is already shown above " +
            "your answer: reply in 1-3 short sentences (advice, clothing, umbrella), do not list the numbers again."
        return CardResult(card, summary, "step_weather", place)
    }

    // ---- Scores (ESPN public scoreboard)

    private val leagues = listOf(
        "soccer/fra.1" to "Ligue 1",
        "soccer/eng.1" to "Premier League",
        "soccer/esp.1" to "LaLiga",
        "soccer/ita.1" to "Serie A",
        "soccer/ger.1" to "Bundesliga",
        "soccer/uefa.champions" to "Champions League",
        "soccer/uefa.europa" to "Europa League",
        "basketball/nba" to "NBA",
        "football/nfl" to "NFL",
        "hockey/nhl" to "NHL",
        "baseball/mlb" to "MLB",
    )
    private val scoreStop = setOf(
        "score", "resultat", "resultats", "match", "matchs", "gagne", "won", "resultado", "ergebnis", "spiel", "les", "des", "the",
        "quel", "quelle", "est", "fait", "hier", "aujourd", "hui", "ce", "soir", "last", "night", "today", "dernier", "derniere",
        "contre", "versus", "vs", "live", "direct", "sur", "pour", "entre", "dans", "une", "avec", "about", "what", "did", "how",
    )

    internal fun plain(s: String): String {
        val from = "àâäáãåçéèêëíìîïñóòôöõúùûüýÿœ"
        val to = "aaaaaaceeeeiiiinooooouuuuyyo"
        return s.lowercase().map { c -> from.indexOf(c).let { if (it >= 0) to[it] else c } }.joinToString("")
    }

    internal fun scoreTokens(q: String): List<String> =
        plain(q).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in scoreStop }

    private suspend fun score(q: String, client: HttpClient): CardResult? {
        val tokens = scoreTokens(q)
        if (tokens.isEmpty()) return null
        val dayMs = 86_400_000L
        val matches = matchesOn(nowMillis(), tokens, client).ifEmpty { matchesOn(nowMillis() - dayMs, tokens, client) }.take(3)
        if (matches.isEmpty()) return null
        fun JsonObject.side(s: String) = this[s]
        val facts = matches.joinToString("; ") { m ->
            // A coming match is sent with the score 0 - 0
            val coming = m["state"].text() == "pre"
            if (coming) return@joinToString "${m.side("home").at("name").text()} - ${m.side("away").at("name").text()} " +
                "has not started yet (${m["league"].text()}, ${m["detail"].text()})"
            "${m.side("home").at("name").text()} ${m.side("home").at("score").text()} - " +
                "${m.side("away").at("score").text()} ${m.side("away").at("name").text()} (${m["league"].text()}, ${m["detail"].text()})"
        }
        return CardResult(
            buildJsonObject {
                put("type", "score")
                put("matches", JsonArray(matches))
            },
            "Exact scores (ESPN): $facts. A score card is already shown above your answer: add at most one short sentence " +
                "of context, do not repeat the numbers.",
            "step_score",
            matches.joinToString(", ") { "${it.side("home").at("name").text()} – ${it.side("away").at("name").text()}" },
        )
    }

    private suspend fun matchesOn(ms: Long, tokens: List<String>, client: HttpClient): List<JsonObject> = coroutineScope {
        val d = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.currentSystemDefault()).date.toString().replace("-", "")
        leagues.map { (path, league) ->
            async {
                try {
                    parseScoreboard(json(client, "https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard?dates=$d"), league, tokens)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }.awaitAll().flatten()
    }

    internal fun parseScoreboard(j: JsonElement, league: String, tokens: List<String>): List<JsonObject> =
        j.at("events").list().mapNotNull { e ->
            val teams = e.at("competitions").list().firstOrNull().at("competitors").list()
            fun name(t: JsonElement) = listOf("displayName", "shortDisplayName", "location").joinToString(" ") { t.at("team").at(it).text().orEmpty() }
            val names = plain(teams.joinToString(" ", transform = ::name))
            val short = teams.map { plain(it.at("team").at("abbreviation").text().orEmpty()) }
            if (tokens.none { it in names || it in short }) return@mapNotNull null
            val home = teams.firstOrNull { it.at("homeAway").text() == "home" } ?: return@mapNotNull null
            val away = teams.firstOrNull { it.at("homeAway").text() == "away" } ?: return@mapNotNull null
            val status = e.at("status")
            buildJsonObject {
                put("league", league)
                for ((side, t) in listOf("home" to home, "away" to away)) {
                    putJsonObject(side) {
                        put("name", t.at("team").at("displayName").text())
                        put("logo", t.at("team").at("logo").text())
                        put("score", t.at("score").text()?.toIntOrNull() ?: 0)
                    }
                }
                put("state", status.at("type").at("state").text())
                put("detail", status.at("type").at("shortDetail").text())
                put("clock", status.at("displayClock").text())
                put("date", e.at("date").text())
            }
        }
}

/** Finds a calculation anywhere in a message ("ok et fais-moi 456+45") and computes it exactly. */
object Calculator {
    private val expression = Regex("\\(*-?\\d+(?:\\.\\d+)?(?:\\s*[-+*/^]\\s*\\(*\\s*-?\\d+(?:\\.\\d+)?\\s*\\)*)+")
    private val intent = Regex(
        "calcul|combien|r[ée]sultat|compute|calculate|how much|what is|what's|wie viel|berechne|cu[áa]nto|\\bfais\\b|\\bfait\\b|\\bdonne|=|\\?",
    )
    // Words that do not count as "another topic" around a calculation.
    private val filler = (
        "ok et alors puis calcul calcule calculer calculez combien font fait fais faire moi me donne dis resultat résultat reponse " +
            "réponse est vaut egal égal egale égale equals is what whats how much compute calculate wie viel ist berechne cuánto cuanto es " +
            "calcula peux tu pouvez vous please svp stp merci le la les de du des un une quel quelle il te plait plaît the of can you " +
            "encore aussi juste voir"
        ).split(' ').toSet()
    private val thousands = Regex("(\\d)[\\u00A0\\u202F](?=\\d{3})")
    private val comma = Regex("(\\d),(\\d)")
    private val timesX = Regex("(\\d)\\s*x\\s*(?=[\\d(])")
    private val wordOperator = Regex(
        "(\\d)\\s*(plus|moins|fois|times|minus|divis[ée] par|divided by|multipli[ée] par)\\s*(?=[\\d(])",
    )

    /** Lower case, symbols and words turned into plain operators ("12 x 5", "3 fois 4", "2,5 + 1"). */
    internal fun normalize(q: String): String = q.lowercase()
        .replace('×', '*').replace('÷', '/').replace('−', '-').replace('–', '-')
        .replace(thousands) { it.groupValues[1] }
        .replace(comma) { "${it.groupValues[1]}.${it.groupValues[2]}" }
        .replace(timesX) { "${it.groupValues[1]}*" }
        .replace(wordOperator) { m ->
            val w = m.groupValues[2]
            val op = when {
                w == "plus" -> "+"
                w == "moins" || w == "minus" -> "-"
                w.startsWith("divi") -> "/"
                else -> "*"
            }
            m.groupValues[1] + op
        }

    private val binary = Regex("(?<=[\\d)])\\s*([-+*/^])\\s*")

    /** "1 + 2" as the card shows it: spaced operators, × ÷ − signs. */
    private fun pretty(expr: String): String = expr.replace(binary) { m ->
        val sign = when (val o = m.groupValues[1]) {
            "*" -> "×"
            "/" -> "÷"
            "-" -> "−"
            else -> o
        }
        " $sign "
    }.replace(Regex("\\s+"), " ").trim()

    private val allowed = Regex("[\\d+\\-*/().^]+")
    private val hasOperation = Regex("\\d\\)*[+\\-*/^]\\(*-?\\d")

    /** Computes one expression. Null when it is not a calculation. */
    fun evaluate(expression: String): JsonObject? {
        val expr = normalize(expression).trim()
        val clean = expr.replace(Regex("\\s+"), "")
        if (clean.length !in 1..80 || !allowed.matches(clean) || !hasOperation.containsMatchIn(clean)) return null
        val v = Parser(clean).parse() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        return buildJsonObject {
            put("type", "calc")
            put("expr", pretty(expr))
            put("result", format(v))
        }
    }

    private val endOfNumberOrWord = Regex("(\\d\\s*|[.,]|\\p{L})$")
    private val dateLike = Regex("\\d{1,4}[-/]\\d{1,2}[-/]\\d{1,4}|\\d{4}[-/]\\d{1,2}|\\d{1,2}[-/]\\d{4}")

    internal fun find(q: String): CardResult? {
        val s = normalize(q)
        val best = expression.findAll(s).maxByOrNull { it.value.length } ?: return null
        // Not the end of a longer number ("1 000 + 5") or of a word.
        if (endOfNumberOrWord.containsMatchIn(s.substring(0, best.range.first))) return null
        val card = evaluate(best.value) ?: return null
        val leftover = s.removeRange(best.range).split(Regex("[^\\p{L}\\p{N}]+")).count { it.length >= 2 && it !in filler }
        val asked = intent.containsMatchIn(s)
        val compact = best.value.replace(Regex("\\s+"), "")
        val minusOnly = compact.none { it in "+*/^" } && ' ' !in best.value.trim()
        // "2024-11-09", "12/05", or a sentence about something else
        if (!asked && (dateLike.matches(compact) || leftover > 2 || (leftover > 0 && minusOnly))) return null
        val line = "${card["expr"].text()} = ${card["result"].text()}"
        val only = leftover <= 1
        val summary = if (only) {
            "Exact result computed by the app: $line. State this result; do not recompute."
        } else {
            "Exact result computed by the app: $line. A calculator card with this result is already shown above your answer: " +
                "do not repeat or recompute it, answer only the rest of the request."
        }
        return CardResult(card, summary, "step_calc", line, only)
    }

    private val tag = Regex("\\[\\[calc:\\s*([^\\]]*?)\\s*\\]\\]", RegexOption.IGNORE_CASE)

    /** Calculator cards asked by the AI with [[calc: 456+45]] (at most 3, no duplicates). */
    fun tags(raw: String): List<JsonObject> =
        tag.findAll(raw).mapNotNull { evaluate(it.groupValues[1]) }.distinctBy { it["expr"].text() }.take(3).toList()

    /** At most 12 significant digits, no trailing zeros. */
    internal fun format(v: Double): String {
        if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e15) return v.toLong().toString()
        val abs = kotlin.math.abs(v)
        if (abs >= 1e15 || abs < 1e-6) return v.toString()
        val integerDigits = kotlin.math.floor(abs).toLong().toString().length
        val decimals = (12 - integerDigits).coerceIn(0, 12)
        val scaled = kotlin.math.round(abs * 10.0.pow(decimals)).toLong().toString().padStart(decimals + 1, '0')
        val text = if (decimals == 0) scaled else scaled.dropLast(decimals) + "." + scaled.takeLast(decimals).trimEnd('0')
        return (if (v < 0) "-" else "") + text.trimEnd('.')
    }

    /** Recursive descent parser for + - * / ^ and parentheses. */
    private class Parser(private val s: String) {
        private var i = 0
        private class Bad : Exception()

        fun parse(): Double? = try {
            sum().takeIf { i == s.length }
        } catch (_: Bad) {
            null
        }

        private fun eat(c: Char): Boolean = (i < s.length && s[i] == c).also { if (it) i++ }

        private fun sum(): Double {
            var v = product()
            while (true) {
                v = when {
                    eat('+') -> v + product()
                    eat('-') -> v - product()
                    else -> return v
                }
            }
        }

        private fun product(): Double {
            var v = signed()
            while (true) {
                v = when {
                    eat('*') -> v * signed()
                    eat('/') -> v / signed()
                    else -> return v
                }
            }
        }

        // The sign applies after the power: -2^2 = -4.
        private fun signed(): Double = if (eat('-')) -signed() else if (eat('+')) signed() else power()

        private fun power(): Double {
            val b = atom()
            return if (eat('^')) b.pow(signed()) else b
        }

        private fun atom(): Double {
            if (eat('(')) return sum().also { if (!eat(')')) throw Bad() }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw Bad()
        }
    }
}
